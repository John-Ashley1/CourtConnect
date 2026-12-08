package com.courtconnect;
import jakarta.persistence.*;
import org.hibernate.annotations.Check;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * One attempt to pay a booking online (SRS FR-022 – FR-025), through Xendit in test mode.
 * The newest attempt is the booking's payment; older ones are its payment history.
 * Columns were paymongo_reference / paymongo_payment_id before Xendit; PaymentColumnsMigration renames them.
 *
 * Refunds are not automatic (SRS FR-075): when a paid booking is cancelled the payment becomes REFUND_DUE, and the
 * facility administrator marks it REFUNDED after returning the money (refunded_at, refunded_by).
 */
@Check(name="ck_payment_amount", constraints="amount > 0")
@Entity @Table(name="payment", indexes=@Index(name="idx_payment_booking", columnList="booking_id"))
public class Payment {
  public enum Status { PENDING, PAID, FAILED, REFUND_DUE, REFUNDED }

  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
  @ManyToOne(optional=false, fetch=FetchType.LAZY) @JoinColumn(name="booking_id", nullable=false) private Booking booking;
  /** Who processed it: XENDIT (older rows: PAYMONGO). */
  @Column(length=20) private String provider = PaymentService.PROVIDER;
  /** Xendit invoice id: the checkout the player was sent to. */
  @Column(name="provider_reference", unique=true, length=100) private String providerReference;
  /** Xendit's payment id once paid (the invoice id when Xendit doesn't give one). */
  @Column(name="provider_payment_id", length=100) private String providerPaymentId;
  /** What the player paid with: "GCash", "Maya", "Card"; "Xendit" until Xendit reports the method. */
  @Column(nullable=false, length=30) private String method;
  @Column(nullable=false, precision=10, scale=2) private BigDecimal amount;
  @Enumerated(EnumType.STRING) @Column(nullable=false, length=10) private Status status = Status.PENDING;
  @Column(name="paid_at") private Instant paidAt;
  @Column(name="refunded_at") private Instant refundedAt;
  /** The facility administrator who marked the refund as returned. */
  @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="refunded_by") private User refundedBy;
  @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt = Instant.now();

  protected Payment(){}
  public Payment(Booking booking, String method, BigDecimal amount){ this.booking=booking; this.method=method; this.amount=amount; }

  public Long getId(){ return id; }
  public Booking getBooking(){ return booking; }
  public String getProvider(){ return provider; }
  public String getProviderReference(){ return providerReference; } public void setProviderReference(String v){ providerReference=v; }
  public String getProviderPaymentId(){ return providerPaymentId; }
  public String getMethod(){ return method; } public void setMethod(String v){ method=v; }
  public BigDecimal getAmount(){ return amount; }
  public Status getStatus(){ return status; } public void setStatus(Status v){ status=v; }
  public Instant getPaidAt(){ return paidAt; }
  public Instant getCreatedAt(){ return createdAt; }
  public Instant getRefundedAt(){ return refundedAt; }
  public User getRefundedBy(){ return refundedBy; }
  public void markPaid(String paymentId, Instant at){ status = Status.PAID; providerPaymentId = paymentId; paidAt = at; }
  /** Paid, but the booking was cancelled (or the slot was gone): the facility owes the player this amount. */
  public void markRefundDue(){ status = Status.REFUND_DUE; }
  public void markRefunded(User by, Instant at){ status = Status.REFUNDED; refundedBy = by; refundedAt = at; }
}
