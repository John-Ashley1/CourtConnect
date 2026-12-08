package com.courtconnect;
import com.courtconnect.BookingDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/** Xendit payments (SRS FR-021 – FR-027). The webhook is public but must carry Xendit's callback token. */
@RestController @RequestMapping("/api/payments")
public class PaymentController {
  private final PaymentService payments; private final BookingExpiry expiry;
  public PaymentController(PaymentService payments, BookingExpiry expiry){ this.payments = payments; this.expiry = expiry; }

  /** method is no longer needed (the player picks GCash, Maya or card on Xendit's page); still accepted from older pages. */
  public record CheckoutRequest(@NotNull(message="Choose a booking.") Long bookingId, @Size(max=30, message="Choose a payment method.") String method) {}

  /** Whether online payment (Xendit) is switched on. When it isn't, the facility administrator confirms bookings. */
  @GetMapping("/config")
  public Map<String,Object> config(){ return Map.of("online_payment", payments.enabled(), "provider", PaymentService.PROVIDER); }

  @PostMapping("/checkout") @PreAuthorize("hasRole('PLAYER')")
  public PaymentService.CheckoutResponse checkout(@AuthenticationPrincipal User me, @Valid @RequestBody CheckoutRequest r){
    expiry.run();
    return payments.startCheckout(me, r.bookingId());
  }

  /** Back from Xendit's page: re-checks the payment with Xendit's API. */
  @PostMapping("/{bookingId}/verify") @PreAuthorize("hasRole('PLAYER')")
  public BookingDto verify(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ return payments.verify(me, bookingId); }

  /** Back from Xendit without paying: closes the open checkout (payment Failed); the booking stays Pending. */
  @PostMapping("/{bookingId}/abandon") @PreAuthorize("hasRole('PLAYER')")
  public BookingDto abandon(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ return payments.abandon(me, bookingId); }

  /** FR-027: the player's payment history. */
  @GetMapping("/mine") @PreAuthorize("hasRole('PLAYER')")
  public PaymentService.PaymentsPage mine(@AuthenticationPrincipal User me,
      @RequestParam(required=false) Integer page, @RequestParam(required=false) Integer size){ return payments.historyPage(me, page, size); }

  /** Xendit invoice callback (set in Xendit's dashboard → Settings → Webhooks → Invoices paid). */
  @PostMapping("/webhook")
  public void webhook(@RequestBody String body, @RequestHeader(value="x-callback-token", required=false) String token){
    payments.webhook(body, token);
  }
}
