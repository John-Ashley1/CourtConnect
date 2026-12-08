package com.courtconnect;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking,Long> {
  boolean existsByQrCode(String qrCode);

  /** Row lock on the booking: status changes (pay, cancel, expire) on the same booking run one at a time. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from Booking b where b.id = :id")
  Optional<Booking> lockById(Long id);
  Optional<Booking> findByQrCode(String qrCode);

  @Query("select b from Booking b join fetch b.court c join fetch c.facility where b.player = :player order by b.slotDate, b.startTime")
  List<Booking> findByPlayer(User player);

  /**
   * My bookings, one page at a time (sorted by the Pageable). Current = Pending or Confirmed and not over yet (an end of
   * 00:00 after the start means midnight); Previous = everything else (FR-052).
   */
  String CURRENT = "b.status in (com.courtconnect.Booking.Status.PENDING, com.courtconnect.Booking.Status.CONFIRMED) "
    + "and (b.slotDate > :today or (b.slotDate = :today and (b.endTime > :now or b.endTime < b.startTime)))";
  @Query(value="select b from Booking b join fetch b.court c join fetch c.facility where b.player = :player and " + CURRENT,
    countQuery="select count(b) from Booking b where b.player = :player and " + CURRENT)
  org.springframework.data.domain.Page<Booking> pageCurrent(User player, LocalDate today, LocalTime now, org.springframework.data.domain.Pageable page);
  @Query(value="select b from Booking b join fetch b.court c join fetch c.facility where b.player = :player and not (" + CURRENT + ")",
    countQuery="select count(b) from Booking b where b.player = :player and not (" + CURRENT + ")")
  org.springframework.data.domain.Page<Booking> pagePrevious(User player, LocalDate today, LocalTime now, org.springframework.data.domain.Pageable page);
  @Query(value="select b from Booking b join fetch b.court c join fetch c.facility where b.player = :player",
    countQuery="select count(b) from Booking b where b.player = :player")
  org.springframework.data.domain.Page<Booking> pageAll(User player, org.springframework.data.domain.Pageable page);
  @Query("select count(b) from Booking b where b.player = :player and " + CURRENT)
  long countCurrent(User player, LocalDate today, LocalTime now);

  @Query("select b from Booking b join fetch b.court c join fetch c.facility f join fetch b.player where f.admin = :admin order by b.slotDate, b.startTime")
  List<Booking> findByFacilityAdmin(User admin);

  /** System-wide summaries (FR-066): every booking on these dates, with court and facility. */
  @Query("select b from Booking b join fetch b.court c join fetch c.facility where b.slotDate between :from and :to")
  List<Booking> findInRange(java.time.LocalDate from, java.time.LocalDate to);

  /** FR-050: confirmed bookings on these dates that haven't had their reminder yet. */
  @Query("select b from Booking b join fetch b.court c join fetch c.facility join fetch b.player where b.status = com.courtconnect.Booking.Status.CONFIRMED "
    + "and b.reminderSentAt is null and b.slotDate between :from and :to")
  List<Booking> findDueForReminder(java.time.LocalDate from, java.time.LocalDate to);

  /** FR-049: a court's upcoming Pending/Confirmed bookings (from today on). */
  @Query("select b from Booking b join fetch b.player where b.court = :court and b.status in (com.courtconnect.Booking.Status.PENDING, com.courtconnect.Booking.Status.CONFIRMED) "
    + "and b.slotDate >= :today order by b.slotDate, b.startTime")
  List<Booking> findActiveFrom(Court court, java.time.LocalDate today);

  @Query("select b.id from Booking b where b.status = :status and b.paymentDeadline < :now")
  List<Long> findIdsDueBefore(Booking.Status status, Instant now);

  long countByPlayerAndStatus(User player, Booking.Status status);
  long countByPlayer(User player);

  @Query("select count(b) from Booking b where b.court = :court and b.status in :statuses and (b.slotDate > :today or (b.slotDate = :today and b.endTime > :now))")
  long countUpcoming(Court court, LocalDate today, LocalTime now, Collection<Booking.Status> statuses);
}
