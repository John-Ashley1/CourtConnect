package com.courtconnect;
import com.courtconnect.XenditClient.Invoice;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Xendit payments (SRS FR-021 – FR-027). Xendit itself is replaced by a mock: tests never call the real API.
 * Covers: no key → fallback, checkout, check on return, verified callback, expiry/failure, retry, history.
 */
@SpringBootTest(properties = "app.xendit.callback-token=cb_test_token") @AutoConfigureMockMvc
class XenditPaymentTest {
  static final String TOKEN = "cb_test_token";
  @MockBean Geocoder geocoder;
  @MockBean XenditClient xendit;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder;
  @Autowired JwtService jwt; @Autowired BookingRepository bookings; @Autowired PaymentRepository payments; @Autowired BookingExpiry expiry;

  String admin, player, tomorrow; long court; JsonNode slots; int invoiceNo;

  @BeforeEach void setUp() throws Exception {
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.3157, 123.8854));
    when(xendit.enabled()).thenReturn(true);
    // createInvoice → a new PENDING invoice inv_<n> with a checkout URL
    when(xendit.createInvoice(anyString(), any(), anyString(), anyLong(), anyString(), anyString(), anyList())).thenAnswer(a -> {
      String id = "inv_" + (++invoiceNo) + "_" + UUID.randomUUID().toString().substring(0, 6);
      return new Invoice(id, a.getArgument(0), "PENDING", a.getArgument(1), "https://checkout-staging.xendit.co/web/" + id, null, null, null, null);
    });
    String n = UUID.randomUUID().toString().substring(0, 6);
    admin = jwt.generate(user("xa-" + n, Role.FACILITY_ADMIN)); player = jwt.generate(user("xp-" + n, Role.PLAYER));
    tomorrow = LocalDate.now(ZoneId.of("Asia/Manila")).plusDays(1).toString();
    long fac = postJson("/api/facilities", admin, Map.of("name", "Pay Hub " + n, "phone", "09170000001", "address", "3 Pay St", "city", "Cebu City")).get("facility_id").asLong();
    court = postJson("/api/facilities/" + fac + "/courts", admin, Map.of("court_name", "Pay Court", "sport_type", "Tennis", "rental_rate", 250)).get("court_id").asLong();
    slots = getJson("/api/courts/" + court + "/slots?date=" + tomorrow, player);
  }

  @Test void withoutKeyOnlinePaymentIsOffAndFacilityConfirms() throws Exception {
    when(xendit.enabled()).thenReturn(false);
    assertThat(getJson("/api/payments/config", player).get("online_payment").asBoolean()).isFalse();
    long id = book(0);
    checkout(id).andExpect(status().isServiceUnavailable())
      .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Online payment is unavailable right now")));
    assertThat(getJson("/api/bookings/" + id, player).get("status").asText()).isEqualTo("PENDING");   // hold kept
    verify(xendit, never()).createInvoice(anyString(), any(), anyString(), anyLong(), anyString(), anyString(), anyList());
  }

  @Test void checkoutThenPaidOnReturn() throws Exception {
    assertThat(getJson("/api/payments/config", player).get("online_payment").asBoolean()).isTrue();
    long id = book(0);
    String url = json.readTree(checkout(id).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("checkout_url").asText();
    assertThat(url).startsWith("https://checkout-staging.xendit.co/web/");

    // The invoice: the booking fee, expiring with the booking's deadline, back to the checkout page
    var duration = org.mockito.ArgumentCaptor.forClass(Long.class);
    verify(xendit).createInvoice(startsWith(getJson("/api/bookings/" + id, player).get("qr_code").asText()), eq(new BigDecimal("250.00")),
      anyString(), duration.capture(), eq("http://localhost:5173/player/checkout/" + id + "?paid=1"),
      eq("http://localhost:5173/player/checkout/" + id + "?cancelled=1"), anyList());
    assertThat(duration.getValue()).isBetween(14 * 60L, 15 * 60L);

    JsonNode b = getJson("/api/bookings/" + id, player);
    assertThat(b.get("payment").get("status").asText()).isEqualTo("PENDING");
    assertThat(b.get("payment").get("provider").asText()).isEqualTo("XENDIT");
    String inv = b.get("payment").get("provider_reference").asText();

    // Back from Xendit before paying: still Pending
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PENDING", "250.00", null));
    assertThat(verifyReturn(id).get("status").asText()).isEqualTo("PENDING");

    // Paid with GCash → Confirmed, Paid, slot Booked, QR reference kept
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PAID", "250.00", "GCASH"));
    b = verifyReturn(id);
    assertThat(b.get("status").asText()).isEqualTo("CONFIRMED");
    assertThat(b.get("qr_code").asText()).startsWith("CC-");
    assertThat(b.get("payment").get("status").asText()).isEqualTo("PAID");
    assertThat(b.get("payment").get("method").asText()).isEqualTo("GCash");
    assertThat(b.get("payment").get("paid_at").isNull()).isFalse();
    assertThat(slotStatus(0)).isEqualTo("BOOKED");
    verifyReturn(id);   // checking again changes nothing
    assertThat(getJson("/api/notifications", player).findValuesAsText("type")).containsOnlyOnce("BOOKING");
  }

  @Test void callbackIsVerifiedWithTokenAndApi() throws Exception {
    long id = book(1);
    checkout(id).andExpect(status().isOk());
    String inv = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    String paidBody = json.writeValueAsString(Map.of("id", inv, "external_id", "x", "status", "PAID", "amount", 250, "payment_channel", "PAYMAYA"));

    webhook(paidBody, null).andExpect(status().isUnauthorized());
    webhook(paidBody, "wrong-token").andExpect(status().isUnauthorized());
    // Right token but Xendit's API says it isn't paid: the callback body alone is not trusted
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PENDING", "250.00", null));
    webhook(paidBody, TOKEN).andExpect(status().isOk());
    assertThat(getJson("/api/bookings/" + id, player).get("status").asText()).isEqualTo("PENDING");
    // Xendit's dashboard "Test" callback for an invoice we don't know: acknowledged, ignored
    webhook(json.writeValueAsString(Map.of("id", "579c8d61f23fa4ca35e52da4", "status", "PAID", "amount", 50000)), TOKEN).andExpect(status().isOk());

    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PAID", "250.00", "PAYMAYA"));
    webhook(paidBody, TOKEN).andExpect(status().isOk());
    webhook(paidBody, TOKEN).andExpect(status().isOk());   // delivered twice
    JsonNode b = getJson("/api/bookings/" + id, player);
    assertThat(b.get("status").asText()).isEqualTo("CONFIRMED");
    assertThat(b.get("payment").get("method").asText()).isEqualTo("Maya");
    assertThat(slotStatus(1)).isEqualTo("BOOKED");
    assertThat(getJson("/api/notifications", player).findValuesAsText("type")).containsOnlyOnce("BOOKING");
    // Shows as paid in the facility's records
    assertThat(getJson("/api/facility-bookings?status=CONFIRMED", admin).get(0).get("payment").get("status").asText()).isEqualTo("PAID");
  }

  @Test void wrongAmountIsNotConfirmed() throws Exception {
    long id = book(2);
    checkout(id).andExpect(status().isOk());
    String inv = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PAID", "1.00", "GCASH"));
    assertThat(verifyReturn(id).get("status").asText()).isEqualTo("PENDING");
  }

  @Test void expiredCheckoutFailsAndBookingExpiresAtItsDeadline() throws Exception {
    long id = book(3);
    checkout(id).andExpect(status().isOk());
    String inv1 = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    // Xendit expired the checkout → payment Failed, booking still Pending (slot still held)
    when(xendit.getInvoice(inv1)).thenReturn(invoice(inv1, "EXPIRED", "250.00", null));
    JsonNode b = verifyReturn(id);
    assertThat(b.get("status").asText()).isEqualTo("PENDING");
    assertThat(b.get("payment").get("status").asText()).isEqualTo("FAILED");
    assertThat(slotStatus(3)).isEqualTo("PENDING");

    // Try again → a new checkout
    checkout(id).andExpect(status().isOk());
    String inv2 = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    assertThat(inv2).isNotEqualTo(inv1);
    // Pay pressed again while that checkout is still open (double click, back button, second tab) → the SAME checkout
    // comes back: no new invoice, nothing expired (idempotent payment start)
    when(xendit.getInvoice(inv2)).thenReturn(invoice(inv2, "PENDING", "250.00", null));
    String again = json.readTree(checkout(id).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("checkout_url").asText();
    assertThat(again).endsWith("/" + inv2);
    assertThat(payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference()).isEqualTo(inv2);
    verify(xendit, never()).expireInvoice(inv2);
    // The player leaves Xendit without paying (abandon closes it) and tries once more → a fresh checkout
    when(xendit.expireInvoice(inv2)).thenReturn(invoice(inv2, "EXPIRED", "250.00", null));
    abandon(id);
    verify(xendit).expireInvoice(inv2);
    checkout(id).andExpect(status().isOk());

    // History: three attempts, newest first
    JsonNode h = getJson("/api/payments/mine", player);
    assertThat(h).hasSize(3);
    assertThat(h.findValuesAsText("status")).containsExactly("PENDING", "FAILED", "FAILED");
    assertThat(h.get(0).get("provider").asText()).isEqualTo("XENDIT");
    assertThat(h.get(0).get("court_name").asText()).isEqualTo("Pay Court");
    assertThat(h.get(2).get("provider_reference").asText()).isEqualTo(inv1);

    // Deadline passes without payment → booking Expired, slot released, open payment Failed
    Booking late = bookings.findById(id).orElseThrow();
    late.setPaymentDeadline(Instant.now().minusSeconds(5));
    bookings.save(late);
    expiry.run();
    b = getJson("/api/bookings/" + id, player);
    assertThat(b.get("status").asText()).isEqualTo("EXPIRED");
    assertThat(b.get("payment").get("status").asText()).isEqualTo("FAILED");
    assertThat(slotStatus(3)).isEqualTo("AVAILABLE");
    checkout(id).andExpect(status().isConflict());
  }

  @Test void paidJustAfterExpiryStillConfirmsWhenSlotIsFree() throws Exception {
    long id = book(4);
    checkout(id).andExpect(status().isOk());
    String inv = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    Booking late = bookings.findById(id).orElseThrow();
    late.setPaymentDeadline(Instant.now().minusSeconds(5));
    bookings.save(late);
    expiry.run();
    assertThat(getJson("/api/bookings/" + id, player).get("payment").get("status").asText()).isEqualTo("FAILED");
    // The callback arrives late but Xendit says it was paid: payment Failed → Paid, booking confirmed again
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PAID", "250.00", "CREDIT_CARD"));
    webhook(json.writeValueAsString(Map.of("id", inv, "status", "PAID")), TOKEN).andExpect(status().isOk());
    JsonNode b = getJson("/api/bookings/" + id, player);
    assertThat(b.get("status").asText()).isEqualTo("CONFIRMED");
    assertThat(b.get("payment").get("method").asText()).isEqualTo("Card");
  }

  @Test void backWithoutPayingClosesCheckoutAsFailed() throws Exception {
    long id = book(6);
    checkout(id).andExpect(status().isOk());
    String inv = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PENDING", "250.00", null));
    when(xendit.expireInvoice(inv)).thenReturn(invoice(inv, "EXPIRED", "250.00", null));
    JsonNode b = abandon(id);
    verify(xendit).expireInvoice(inv);
    assertThat(b.get("status").asText()).isEqualTo("PENDING");             // can still pay before the deadline
    assertThat(b.get("payment").get("status").asText()).isEqualTo("FAILED");
    assertThat(slotStatus(6)).isEqualTo("PENDING");
    abandon(id);                                                             // again: nothing open, nothing to do
    verify(xendit, times(1)).expireInvoice(inv);

    // Paid just before coming back (e.g. the redirect was slow): confirmed, not failed
    checkout(id).andExpect(status().isOk());
    String inv2 = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    when(xendit.getInvoice(inv2)).thenReturn(invoice(inv2, "PENDING", "250.00", null), invoice(inv2, "PAID", "250.00", "GCASH"));
    when(xendit.expireInvoice(inv2)).thenThrow(new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "Xendit couldn't process the request."));
    b = abandon(id);
    assertThat(b.get("status").asText()).isEqualTo("CONFIRMED");
    assertThat(b.get("payment").get("status").asText()).isEqualTo("PAID");
  }

  @Test void cancelledPaidBookingIsRefundDueUntilFacilityMarksItRefunded() throws Exception {
    long id = payFor(7, "GCASH");
    // Player cancels a paid booking → payment Refund due on both sides; the facility is told to return it
    mvc.perform(post("/api/bookings/" + id + "/cancel").header("Authorization", "Bearer " + player)).andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.payment.status").value("REFUND_DUE"));
    JsonNode rec = record(id);
    assertThat(rec.get("payment").get("status").asText()).isEqualTo("REFUND_DUE");
    assertThat(rec.get("payment").get("amount").decimalValue()).isEqualByComparingTo("250");
    assertThat(getJson("/api/notifications", admin).toString()).contains("They paid ₱250.00 online: return it to them");
    assertThat(getJson("/api/facility-bookings?period=all&payment=REFUND_DUE", admin).findValuesAsText("booking_id")).containsExactly(String.valueOf(id));
    assertThat(getJson("/api/facility-bookings?period=all&payment=PAID", admin).findValuesAsText("booking_id")).doesNotContain(String.valueOf(id));

    // Only this facility's administrator can mark it; players can't
    String otherAdmin = jwt.generate(user("xo-" + UUID.randomUUID().toString().substring(0, 6), Role.FACILITY_ADMIN));
    mvc.perform(post("/api/facility-bookings/" + id + "/refund").header("Authorization", "Bearer " + otherAdmin)).andExpect(status().isNotFound());
    mvc.perform(post("/api/facility-bookings/" + id + "/refund").header("Authorization", "Bearer " + player)).andExpect(status().isForbidden());

    // Marked refunded → Refunded with when and by whom; the player is notified; can't be done twice
    mvc.perform(post("/api/facility-bookings/" + id + "/refund").header("Authorization", "Bearer " + admin)).andExpect(status().isOk())
      .andExpect(jsonPath("$.payment.status").value("REFUNDED")).andExpect(jsonPath("$.payment.refunded_by").value(org.hamcrest.Matchers.startsWith("User xa-")))
      .andExpect(jsonPath("$.payment.refunded_at").isNotEmpty());
    mvc.perform(post("/api/facility-bookings/" + id + "/refund").header("Authorization", "Bearer " + admin)).andExpect(status().isConflict());
    assertThat(getJson("/api/bookings/" + id, player).get("payment").get("status").asText()).isEqualTo("REFUNDED");
    assertThat(getJson("/api/bookings/mine", player).toString()).contains("\"REFUNDED\"");
    JsonNode notes = getJson("/api/notifications", player);
    assertThat(notes.toString()).contains("has returned your ₱250.00 payment for cancelled booking");
    assertThat(getJson("/api/payments/mine", player).get(0).get("status").asText()).isEqualTo("REFUNDED");
  }

  @Test void facilityCancellingPaidBookingAlsoOwesRefund() throws Exception {
    long id = payFor(8, "PAYMAYA");
    mvc.perform(post("/api/facility-bookings/" + id + "/cancel").header("Authorization", "Bearer " + admin)).andExpect(status().isOk())
      .andExpect(jsonPath("$.payment.status").value("REFUND_DUE"));
    assertThat(getJson("/api/notifications", player).toString()).contains("The facility will return your ₱250.00 payment");
  }

  @Test void unpaidCancelledBookingShowsNoPayment() throws Exception {
    long id = book(9);
    checkout(id).andExpect(status().isOk());   // started paying, never finished
    mvc.perform(post("/api/bookings/" + id + "/cancel").header("Authorization", "Bearer " + player)).andExpect(status().isOk())
      .andExpect(jsonPath("$.payment").doesNotExist());
    assertThat(record(id).get("payment").isNull()).isTrue();
    assertThat(getJson("/api/facility-bookings?period=all&payment=NONE", admin).findValuesAsText("booking_id")).contains(String.valueOf(id));
    mvc.perform(post("/api/facility-bookings/" + id + "/refund").header("Authorization", "Bearer " + admin)).andExpect(status().isConflict());
    assertThat(getJson("/api/payments/mine", player).get(0).get("status").asText()).isEqualTo("FAILED");   // still in the history
    mvc.perform(get("/api/facility-bookings?payment=SOMETHING").header("Authorization", "Bearer " + admin)).andExpect(status().isBadRequest());
  }

  @Test void othersCannotSeeOrPayMyBooking() throws Exception {
    long id = book(5);
    String other = jwt.generate(user("xo-" + UUID.randomUUID().toString().substring(0, 6), Role.PLAYER));
    mvc.perform(post("/api/payments/checkout").header("Authorization", "Bearer " + other).contentType(MediaType.APPLICATION_JSON)
      .content(json.writeValueAsString(Map.of("bookingId", id)))).andExpect(status().isNotFound());
    mvc.perform(post("/api/payments/" + id + "/verify").header("Authorization", "Bearer " + other)).andExpect(status().isNotFound());
    assertThat(getJson("/api/payments/mine", other)).isEmpty();
    mvc.perform(get("/api/payments/mine").header("Authorization", "Bearer " + admin)).andExpect(status().isForbidden());
  }

  // ---------- helpers ----------

  private static Invoice invoice(String id, String status, String amount, String channel){
    boolean paid = status.equals("PAID");
    return new Invoice(id, "ext", status, new BigDecimal(amount), "https://checkout-staging.xendit.co/web/" + id,
      channel == null ? null : channel.equals("CREDIT_CARD") ? "CREDIT_CARD" : "EWALLET", channel, paid ? "pay_" + id : null, paid ? Instant.now() : null);
  }
  /** Books the slot and pays it through (mocked) Xendit; returns the booking id. */
  private long payFor(int slot, String channel) throws Exception {
    long id = book(slot);
    checkout(id).andExpect(status().isOk());
    String inv = payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow()).orElseThrow().getProviderReference();
    when(xendit.getInvoice(inv)).thenReturn(invoice(inv, "PAID", "250.00", channel));
    assertThat(verifyReturn(id).get("status").asText()).isEqualTo("CONFIRMED");
    return id;
  }
  private JsonNode record(long id) throws Exception {
    for (JsonNode r : getJson("/api/facility-bookings?period=all", admin)) if (r.get("booking_id").asLong() == id) return r;
    throw new AssertionError("booking " + id + " not in the facility's records");
  }
  private long book(int slot) throws Exception {
    return postJson("/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(slots.get(slot).get("slot_id").asLong()))).get("booking_id").asLong();
  }
  private String slotStatus(int i) throws Exception { return getJson("/api/courts/" + court + "/slots?date=" + tomorrow, player).get(i).get("status").asText(); }
  private ResultActions checkout(long id) throws Exception {
    return mvc.perform(post("/api/payments/checkout").header("Authorization", "Bearer " + player).contentType(MediaType.APPLICATION_JSON)
      .content(json.writeValueAsString(Map.of("bookingId", id))));
  }
  private JsonNode verifyReturn(long id) throws Exception {
    return json.readTree(mvc.perform(post("/api/payments/" + id + "/verify").header("Authorization", "Bearer " + player))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  }
  private JsonNode abandon(long id) throws Exception {
    return json.readTree(mvc.perform(post("/api/payments/" + id + "/abandon").header("Authorization", "Bearer " + player))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  }
  private ResultActions webhook(String body, String token) throws Exception {
    var req = post("/api/payments/webhook").contentType(MediaType.APPLICATION_JSON).content(body);
    if (token != null) req.header("x-callback-token", token);
    return mvc.perform(req);
  }
  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private JsonNode postJson(String url, String token, Object body) throws Exception {
    return json.readTree(mvc.perform(post(url).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
      .content(json.writeValueAsString(body))).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  }
  private JsonNode getJson(String url, String token) throws Exception {
    return TestPages.items(json.readTree(mvc.perform(get(url).header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)));
  }
}
