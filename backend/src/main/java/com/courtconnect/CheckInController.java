package com.courtconnect;
import com.courtconnect.BookingDtos.BookingDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** FR-028: QR check-in at the court, for facility administrators of the booking's facility only. */
@RestController @RequestMapping("/api/check-in") @PreAuthorize("hasRole('FACILITY_ADMIN')")
public class CheckInController {
  private final CheckInService checkIn;
  public CheckInController(CheckInService checkIn){ this.checkIn = checkIn; }

  /** Verifies a booking code (the content of the player's QR code). GET /api/check-in/{code} */
  @GetMapping("/{code}")
  public BookingDto verify(@AuthenticationPrincipal User me, @PathVariable String code){ return checkIn.verify(me, code); }

  /** Checks the player in. POST /api/check-in/{bookingId} */
  @PostMapping("/{bookingId:\\d+}")
  public BookingDto checkIn(@AuthenticationPrincipal User me, @PathVariable Long bookingId){ return checkIn.checkIn(me, bookingId); }
}
