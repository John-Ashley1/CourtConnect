package com.courtconnect;
import com.courtconnect.BookingDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/**
 * Bookings: players book, view and cancel their own (/api/bookings); facility administrators see and cancel
 * bookings at their facilities (/api/facility-bookings); facility administrators block slots (/api/slots).
 * Overdue holds are expired first, so every answer reflects FR-019.
 */
@RestController
public class BookingController {
  private final BookingService bookings; private final ScheduleService schedule; private final BookingExpiry expiry;
  public BookingController(BookingService bookings, ScheduleService schedule, BookingExpiry expiry){
    this.bookings = bookings; this.schedule = schedule; this.expiry = expiry; }

  // ---- player ----

  @GetMapping("/api/bookings/mine") @PreAuthorize("hasRole('PLAYER')")
  public BookingService.MyBookingsPage mine(@AuthenticationPrincipal User me, @RequestParam(required=false) String view,
      @RequestParam(required=false) Integer page, @RequestParam(required=false) Integer size){ expiry.run(); return bookings.pageMine(me, view, page, size); }

  @GetMapping("/api/bookings/{bookingId}") @PreAuthorize("hasRole('PLAYER')")
  public BookingDto get(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ expiry.run(); return bookings.getMine(me, bookingId); }

  @PostMapping("/api/bookings") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('PLAYER')")
  public BookingDto hold(@AuthenticationPrincipal User me, @Valid @RequestBody HoldRequest r){ expiry.run(); return bookings.hold(me, r); }

  /** FR-059: the booking's history (status changes, payment, check-in). */
  @GetMapping("/api/bookings/{bookingId}/history") @PreAuthorize("hasRole('PLAYER')")
  public List<BookingService.EventDto> history(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ return bookings.historyForPlayer(me, bookingId); }

  @PostMapping("/api/bookings/{bookingId}/cancel") @PreAuthorize("hasRole('PLAYER')")
  public BookingDto cancel(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ expiry.run(); return bookings.cancelMine(me, bookingId); }

  // ---- facility administrator ----

  @GetMapping("/api/facility-bookings") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public BookingService.FacilityBookingsPage facilityBookings(@AuthenticationPrincipal User me, @RequestParam(required=false) String q,
      @RequestParam(required=false) String status, @RequestParam(required=false) Long facilityId,
      @RequestParam(defaultValue="upcoming") String period, @RequestParam(required=false) String payment,
      @RequestParam(required=false) Integer page, @RequestParam(required=false) Integer size){
    expiry.run();
    return bookings.pageForFacility(me, q, status, facilityId, period, payment, page, size);
  }

  @GetMapping("/api/facility-bookings/{bookingId}/history") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public List<BookingService.EventDto> facilityHistory(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ return bookings.historyForFacility(me, bookingId); }

  @PostMapping("/api/facility-bookings/{bookingId}/confirm") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public BookingDto facilityConfirm(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ expiry.run(); return bookings.confirmForFacility(me, bookingId); }

  /** Refunds are manual (FR-075): the administrator marks a cancelled paid booking's payment as returned. */
  @PostMapping("/api/facility-bookings/{bookingId}/refund") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public BookingDto facilityRefund(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ return bookings.markRefunded(me, bookingId); }

  @PostMapping("/api/facility-bookings/{bookingId}/cancel") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public BookingDto facilityCancel(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ expiry.run(); return bookings.cancelForFacility(me, bookingId); }

  @PostMapping("/api/slots/{slotId}/block") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public SlotDto block(@AuthenticationPrincipal User me, @PathVariable Long slotId, @Valid @RequestBody(required=false) BlockRequest r){
    return schedule.block(me, slotId, r == null ? null : r.reason()); }

  @PostMapping("/api/slots/{slotId}/unblock") @PreAuthorize("hasRole('FACILITY_ADMIN')")
  public SlotDto unblock(@AuthenticationPrincipal User me, @PathVariable Long slotId){ return schedule.unblock(me, slotId); }
}
