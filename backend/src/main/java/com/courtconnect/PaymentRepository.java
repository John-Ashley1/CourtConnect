package com.courtconnect;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment,Long> {
  Optional<Payment> findFirstByBookingOrderByIdDesc(Booking booking);
  Optional<Payment> findByProviderReference(String reference);
  /** Every payment of these bookings, newest first, so the first one per booking is its current payment. */
  @Query("select p from Payment p where p.booking in :bookings order by p.id desc")
  List<Payment> findForBookings(Collection<Booking> bookings);
  /** A player's payment history, newest first, with booking, court and facility loaded. */
  @Query("select p from Payment p join fetch p.booking b join fetch b.court c join fetch c.facility where b.player = :player order by p.id desc")
  List<Payment> findByPlayer(User player);
  @Query(value="select p from Payment p join fetch p.booking b join fetch b.court c join fetch c.facility where b.player = :player order by p.id desc",
    countQuery="select count(p) from Payment p where p.booking.player = :player")
  org.springframework.data.domain.Page<Payment> pageByPlayer(User player, org.springframework.data.domain.Pageable page);
  /** [status, count, sum(amount)] per payment status, for the summary above the paged history. */
  @Query("select p.status, count(p), sum(p.amount) from Payment p where p.booking.player = :player group by p.status")
  List<Object[]> totalsByStatus(User player);
}
