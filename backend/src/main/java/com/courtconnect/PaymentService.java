package com.courtconnect;
import com.courtconnect.BookingDtos.*;
import com.courtconnect.XenditClient.Invoice;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Online payment through Xendit, test mode (SRS FR-021 – FR-027).
 *  1. startCheckout: creates a Xendit invoice for booking.total_fee (GCash, Maya, cards) that expires with the
 *     booking's payment deadline; the player pays on Xendit's checkout page (FR-022, FR-023).
 *  2. Xendit sends the player back to /player/checkout/{id}?paid=1 (or ?cancelled=1) → verify asks Xendit's API for
 *     the invoice's status. This works on localhost, without a webhook (FR-024).
 *  3. Xendit also calls /api/payments/webhook. The x-callback-token header must match XENDIT_CALLBACK_TOKEN, and the
 *     invoice is then re-read from Xendit's API, so a forged callback can't confirm anything (FR-024).
 *  Paid → payment PAID, booking CONFIRMED, slots BOOKED; the booking's QR code is its confirmation (FR-025, FR-026).
 *  Expired / abandoned → payment FAILED; the booking stays Pending until its deadline, then BookingExpiry expires it.
 * Without XENDIT_SECRET_KEY online payment is off and facility administrators confirm bookings instead.
 */
@Service
public class PaymentService {
  private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
  static final String PROVIDER = "XENDIT";
  /** Xendit won't take less than ₱1, and a minute is too little time to pay. */
  static final BigDecimal MIN_AMOUNT = BigDecimal.ONE;
  static final long MIN_SECONDS_LEFT = 60;

  private final BookingService bookings; private final PaymentRepository payments; private final BookingRepository bookingRepo;
  private final NotificationService notifications; private final AppClock clock; private final ObjectMapper json;
  private final XenditClient xendit; private final String callbackToken, frontendUrl;

  public PaymentService(BookingService bookings, PaymentRepository payments, BookingRepository bookingRepo, NotificationService notifications,
                        AppClock clock, ObjectMapper json, XenditClient xendit,
                        @Value("${app.xendit.callback-token:}") String callbackToken, @Value("${app.frontend-url}") String frontendUrl){
    this.bookings = bookings; this.payments = payments; this.bookingRepo = bookingRepo; this.notifications = notifications;
    this.clock = clock; this.json = json; this.xendit = xendit;
    this.callbackToken = callbackToken.trim(); this.frontendUrl = frontendUrl.replaceAll("/+$", "");
  }

  public record CheckoutResponse(String checkout_url) {}

  /** FR-027: one payment attempt in the player's payment history. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class) @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PaymentHistoryDto(Long paymentId, Long bookingId, String qrCode, String bookingStatus, String courtName, String facilityName,
                                  String slotDate, String startTime, String endTime, String method, BigDecimal amount, String status,
                                  String provider, String providerReference, Instant createdAt, Instant paidAt) {}

  /** True when XENDIT_SECRET_KEY is set. Until then players don't pay online; the facility confirms bookings. */
  public boolean enabled(){ return xendit.enabled(); }

  @Transactional
  public CheckoutResponse startCheckout(User player, Long bookingId){
    Booking b = bookings.lockMine(player, bookingId);   // ownership first: another player's id is "not found" in every case
    if (!xendit.enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
      "Online payment isn't available right now. Your booking is still held; the facility can confirm it.");
    String back = frontendUrl + "/player/checkout/" + b.getId();
    // A previous checkout may have been paid already (callback not here yet): check it before starting another one.
    // If it was, the booking is now confirmed; send the player to the "back from Xendit" page, which shows that.
    Optional<Payment> previous = payments.findFirstByBookingOrderByIdDesc(b).filter(p -> p.getStatus() == Payment.Status.PENDING);
    if (previous.isPresent() && previous.get().getProviderReference() != null) {
      Invoice open = xendit.getInvoice(previous.get().getProviderReference());
      apply(b, previous.get(), open);
      if (previous.get().getStatus() == Payment.Status.PAID) return new CheckoutResponse(back + "?paid=1");
      // Idempotent: a second "Pay" (double click, back button, two tabs) reuses the checkout that is still open
      // instead of creating another invoice. Its expiry is the booking's payment deadline, so it is still valid.
      if (previous.get().getStatus() == Payment.Status.PENDING && "PENDING".equals(open.status()) && open.invoiceUrl() != null
          && b.getStatus() == Booking.Status.PENDING && clock.now().isBefore(b.getPaymentDeadline()))
        return new CheckoutResponse(open.invoiceUrl());
    }
    long secondsLeft = Duration.between(clock.now(), b.getPaymentDeadline()).getSeconds();
    if (b.getStatus() != Booking.Status.PENDING || secondsLeft <= 0)
      throw new ApiException(HttpStatus.CONFLICT, "Booking " + b.getQrCode() + " is no longer waiting for payment.");
    if (secondsLeft < MIN_SECONDS_LEFT)
      throw new ApiException(HttpStatus.CONFLICT, "Less than a minute is left to pay for " + b.getQrCode() + ". Book the slot again to get a new hold.");
    if (b.getTotalFee().compareTo(MIN_AMOUNT) < 0)
      throw new ApiException(HttpStatus.BAD_REQUEST, "Xendit can only take payments of ₱1 or more.");

    // Close the older unpaid checkout so the booking can't be paid twice.
    previous.filter(p -> p.getStatus() == Payment.Status.PENDING).ifPresent(p -> {
      p.setStatus(Payment.Status.FAILED);
      if (p.getProviderReference() != null)
        try { xendit.expireInvoice(p.getProviderReference()); }
        catch (ApiException e) { log.warn("Could not close Xendit invoice {}: {}", p.getProviderReference(), e.getMessage()); }
    });

    String what =b.getCourt().getCourtName() + " · " + BookingService.when(b);
    Invoice inv = xendit.createInvoice(
      b.getQrCode() + "-" + clock.now().getEpochSecond(), b.getTotalFee(),
      "CourtConnect booking " + b.getQrCode() + ": " + what + " at " + b.getCourt().getFacility().getName(),
      secondsLeft, back + "?paid=1", back + "?cancelled=1",
      List.of(Map.of("name", what, "quantity", 1, "price", b.getTotalFee(), "category", "Court booking")));
    if (inv.id() == null || inv.invoiceUrl() == null)
      throw new ApiException(HttpStatus.BAD_GATEWAY, "Xendit didn't start the checkout. You haven't been charged. Try again.");

    Payment p = new Payment(b, "Xendit", b.getTotalFee());
    p.setProviderReference(inv.id());
    payments.save(p);
    return new CheckoutResponse(inv.invoiceUrl());
  }

  /** The player is back from Xendit: ask Xendit's API whether the latest checkout was paid (works without a webhook). */
  @Transactional
  public BookingDto verify(User player, Long bookingId){
    Booking b = bookings.lockMine(player, bookingId);
    payments.findFirstByBookingOrderByIdDesc(b)
      .filter(p -> p.getStatus() == Payment.Status.PENDING && p.getProviderReference() != null && xendit.enabled())
      .ifPresent(p -> apply(b, p, xendit.getInvoice(p.getProviderReference())));
    return bookings.dto(b);
  }

  /**
   * The player came back from Xendit without paying (?cancelled=1, e.g. the GCash payment failed or they left).
   * The open checkout is closed at Xendit and recorded as FAILED; the booking stays Pending so they can try again
   * before the deadline. If Xendit says it was paid after all, the booking is confirmed instead.
   */
  @Transactional
  public BookingDto abandon(User player, Long bookingId){
    Booking b = bookings.lockMine(player, bookingId);
    payments.findFirstByBookingOrderByIdDesc(b)
      .filter(p -> p.getStatus() == Payment.Status.PENDING && p.getProviderReference() != null && xendit.enabled())
      .ifPresent(p -> {
        apply(b, p, xendit.getInvoice(p.getProviderReference()));
        if (p.getStatus() != Payment.Status.PENDING) return;
        Invoice after;
        try { after = xendit.expireInvoice(p.getProviderReference()); }
        catch (ApiException e) { after = xendit.getInvoice(p.getProviderReference()); }   // e.g. paid in the meantime
        apply(b, p, after);
      });
    return bookings.dto(b);
  }

  /** FR-027: every payment attempt of the player's bookings, newest first. */
  @Transactional(readOnly = true)
  /** One page of the history, plus totals over all of the player's payments (the summary cards). */
  @com.fasterxml.jackson.databind.annotation.JsonNaming(com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record PaymentsPage(List<PaymentHistoryDto> items, int page, int size, long totalItems, int totalPages,
                             BigDecimal paidTotal, long paidCount, long failedCount, long pendingCount) {}

  @Transactional(readOnly = true)
  public PaymentsPage historyPage(User player, Integer page, Integer size){
    Paging.PageDto<PaymentHistoryDto> p = history(player, page, size);
    BigDecimal paid = BigDecimal.ZERO; long paidN = 0, failedN = 0, pendingN = 0;
    for (Object[] row : payments.totalsByStatus(player)) {
      Payment.Status st = (Payment.Status) row[0]; long n = ((Number) row[1]).longValue();
      if (st == Payment.Status.PAID) { paidN = n; paid = (BigDecimal) row[2]; }
      else if (st == Payment.Status.FAILED) failedN = n;
      else if (st == Payment.Status.PENDING) pendingN = n;
    }
    return new PaymentsPage(p.items(), p.page(), p.size(), p.totalItems(), p.totalPages(), paid, paidN, failedN, pendingN);
  }

  Paging.PageDto<PaymentHistoryDto> history(User player, Integer page, Integer size){
    return Paging.PageDto.of(payments.pageByPlayer(player, Paging.request(page, size, org.springframework.data.domain.Sort.unsorted())), p -> {
      Booking b = p.getBooking();
      return new PaymentHistoryDto(p.getId(), b.getId(), b.getQrCode(), b.getStatus().name(), b.getCourt().getCourtName(),
        b.getCourt().getFacility().getName(), b.getSlotDate().toString(), BookingDtos.hms(b.getStartTime()), BookingDtos.hms(b.getEndTime()),
        p.getMethod(), p.getAmount(), p.getStatus().name(), p.getProvider(), p.getProviderReference(), p.getCreatedAt(), p.getPaidAt());
    });
  }

  /**
   * Xendit invoice callback. Rejected unless the x-callback-token header equals XENDIT_CALLBACK_TOKEN; then the invoice
   * is read again from Xendit's API (the callback body alone is never trusted). Unknown invoices (e.g. the dashboard's
   * "Test" callback) are acknowledged and ignored.
   */
  @Transactional
  public void webhook(String rawBody, String token){
    if (callbackToken.isEmpty()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Callback not configured.");
    if (!StringUtils.hasText(token) || !MessageDigest.isEqual(callbackToken.getBytes(StandardCharsets.UTF_8), token.trim().getBytes(StandardCharsets.UTF_8)))
      throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid callback token.");
    JsonNode body;
    try { body = json.readTree(rawBody); } catch (Exception e) { throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid JSON."); }
    String invoiceId = body.path("id").asText("");
    Optional<Payment> found = invoiceId.isEmpty() ? Optional.empty() : payments.findByProviderReference(invoiceId);
    if (found.isEmpty()) { log.info("Xendit callback for an unknown invoice ({}), ignored.", body.path("status").asText()); return; }
    Payment p = found.get();
    Booking b = bookingRepo.lockById(p.getBooking().getId()).orElseThrow();
    apply(b, p, xendit.enabled() ? xendit.getInvoice(invoiceId) : Invoice.from(body));
  }

  /** Applies an invoice's status to its payment (and booking). Safe to run more than once. */
  private void apply(Booking b, Payment p, Invoice inv){
    if (p.getStatus() == Payment.Status.PAID) return;
    if (inv.paid()) {
      if (inv.amount() == null || inv.amount().compareTo(p.getAmount()) != 0) {
        log.warn("Xendit invoice {} for {} is paid but its amount ({}) isn't the booking fee ({}); not confirmed.", inv.id(), b.getQrCode(), inv.amount(), p.getAmount());
        return;
      }
      p.setMethod(methodLabel(inv));
      settle(b, p, inv.paymentId() != null ? inv.paymentId() : inv.id(), inv.paidAt());
    } else if (inv.expired() && p.getStatus() == Payment.Status.PENDING) {
      p.setStatus(Payment.Status.FAILED);   // the booking stays Pending until its own deadline
    }
  }

  private void settle(Booking b, Payment p, String providerPaymentId, Instant paidAt){
    p.markPaid(providerPaymentId, paidAt != null ? paidAt : clock.now());
    if (!bookings.confirmPaid(b)) {
      p.markRefundDue();   // paid for a booking that can't go ahead: the facility returns it and marks it refunded
      log.warn("Booking {} was paid ({}) but is {} and its slots are taken; it needs a manual refund.", b.getQrCode(), providerPaymentId, b.getStatus());
      notifications.send(b.getPlayer(), Notification.Type.PAYMENT, "We received your payment for " + b.getQrCode()
        + ", but the booking had already " + (b.getStatus() == Booking.Status.CANCELLED ? "been cancelled" : "expired and the slot was taken")
        + ". Contact " + b.getCourt().getFacility().getName() + " for a refund (Xendit ref " + p.getProviderReference() + ").");
      notifications.send(b.getCourt().getFacility().getAdmin(), Notification.Type.PAYMENT, b.getPlayer().getFullName() + " paid for " + b.getQrCode()
        + " after it was " + b.getStatus().name().toLowerCase() + ". Please return it, then mark it refunded in Booking records (Xendit ref " + p.getProviderReference() + ").");
    }
  }

  /** Xendit's payment_channel / payment_method → the label players see. */
  static String methodLabel(Invoice inv){
    String ch = inv.paymentChannel() == null ? "" : inv.paymentChannel().toUpperCase(Locale.ROOT);
    String m = inv.paymentMethod() == null ? "" : inv.paymentMethod().toUpperCase(Locale.ROOT);
    if (ch.equals("GCASH")) return "GCash";
    if (ch.equals("PAYMAYA") || ch.equals("MAYA")) return "Maya";
    if (m.equals("CREDIT_CARD") || ch.equals("CREDIT_CARD")) return "Card";
    return ch.isEmpty() ? "Xendit" : ch.charAt(0) + ch.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
  }
}
