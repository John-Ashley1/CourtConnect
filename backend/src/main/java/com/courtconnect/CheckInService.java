package com.courtconnect;
import com.courtconnect.BookingDtos.BookingDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * FR-028: a facility administrator verifies the code in a player's QR confirmation and checks the player in.
 * Rules (the server decides; the page only shows the result):
 *  - only bookings at the administrator's own facilities (others: "not found", so codes can't be probed);
 *  - only Confirmed bookings (paid online, or confirmed by the facility);
 *  - on the booking's date, from {@code app.checkin.opens-minutes-before} minutes before the start until it ends;
 *  - once: a second check-in is refused and shows when and by whom it was done.
 */
@Service
public class CheckInService {
  /** Booking codes: CC-YYMM-XXXXXX, the X part from BookingService's alphabet (no 0/O, 1/I/L). */
  static final Pattern CODE = Pattern.compile("^CC-\\d{4}-[A-Z0-9]{6}$");
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US);
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US);

  private final BookingRepository bookings; private final BookingService bookingService; private final AppClock clock;
  private final int opensMinutesBefore;

  public CheckInService(BookingRepository bookings, BookingService bookingService, AppClock clock,
                        @Value("${app.checkin.opens-minutes-before:60}") int opensMinutesBefore){
    this.bookings = bookings; this.bookingService = bookingService; this.clock = clock; this.opensMinutesBefore = opensMinutesBefore;
  }

  /** Looks up a code (typed or scanned) at the administrator's facilities. */
  @Transactional(readOnly = true)
  public BookingDto verify(User admin, String rawCode){
    String code = normalize(rawCode);
    Booking b = bookings.findByQrCode(code).filter(x -> ownedBy(x, admin))
      .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No booking with code " + code + " at your facilities. Check the code with the player."));
    return bookingService.dto(b);
  }

  @Transactional
  public BookingDto checkIn(User admin, Long bookingId){
    Booking b = bookings.lockById(bookingId).filter(x -> ownedBy(x, admin))
      .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Booking not found at your facilities."));
    if (b.getCheckedInAt() != null)
      throw new ApiException(HttpStatus.CONFLICT, "Booking " + b.getQrCode() + " was already checked in at "
        + b.getCheckedInAt().atZone(clock.zone()).format(TIME) + (b.getCheckedInBy() == null ? "" : " by " + b.getCheckedInBy().getFullName()) + ".");
    if (b.getStatus() != Booking.Status.CONFIRMED)
      throw new ApiException(HttpStatus.CONFLICT, "Booking " + b.getQrCode() + " is " + (b.getStatus() == Booking.Status.PENDING ? "not paid or confirmed yet" : b.getStatus().name().toLowerCase())
        + ", so the player can't be checked in for it.");
    LocalDateTime now = clock.localNow(), start = LocalDateTime.of(b.getSlotDate(), b.getStartTime());
    if (!b.getSlotDate().equals(now.toLocalDate()))
      throw new ApiException(HttpStatus.CONFLICT, "Booking " + b.getQrCode() + " is for " + b.getSlotDate().format(DAY) + ", not today.");
    LocalDateTime opens = start.minusMinutes(opensMinutesBefore);
    if (now.isBefore(opens))
      throw new ApiException(HttpStatus.CONFLICT, "Check-in for " + b.getQrCode() + " opens at " + opens.format(TIME) + " (" + opensMinutesBefore + " minutes before it starts).");
    if (clock.hasEnded(b.getSlotDate(), b.getEndTime()))
      throw new ApiException(HttpStatus.CONFLICT, "Booking " + b.getQrCode() + " ended at " + b.getEndTime().format(TIME) + ", so it can't be checked in any more.");
    b.checkIn(admin, clock.now());
    bookingService.record(b, Booking.Status.CONFIRMED, Booking.Status.CONFIRMED, admin, "FACILITY_ADMIN", "Checked in at the court (QR verified)");
    return bookingService.dto(b);
  }

  /** Trims, upper-cases and checks the code's shape (a QR may carry spaces or lower case). */
  static String normalize(String raw){
    String code = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    if (code.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "code", "Enter the booking code shown under the player's QR code.");
    if (!CODE.matcher(code).matches())
      throw new ApiException(HttpStatus.BAD_REQUEST, "code", "That isn't a CourtConnect booking code. Codes look like CC-2611-AB3CD4.");
    return code;
  }

  private static boolean ownedBy(Booking b, User admin){ return b.getCourt().getFacility().getAdmin().getId().equals(admin.getId()); }
}
