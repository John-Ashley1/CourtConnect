package com.courtconnect;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Reports (FR-061 – FR-066), built from recorded bookings (FR-059), payments and time slots.
 * Periods are the last N days by playing date, today included.
 *  - Facility report: only the signed-in facility administrator's own facilities (FR-064).
 *  - System summary and facility monitoring: system administrators (controller checks the role).
 */
@Service
public class ReportService {
  static final int MIN_HOUR = 6, MAX_HOUR = 21;

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record HourCount(int hour, int count) {}
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record CourtCount(Long courtId, String courtName, String facilityName, int count) {}
  /** FR-061 – FR-063. utilization = booked ÷ bookable (not blocked) slots in the period. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record FacilityReport(int days, String from, String to, int total, int confirmed, int cancelled, int expired, int pending,
                               BigDecimal paidValue, BigDecimal refundDue, double utilization, int bookedSlots, int bookableSlots,
                               List<HourCount> peak, List<CourtCount> byCourt) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record FacilityRank(Long facilityId, String name, int bookings) {}
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record Services(boolean payments, boolean weather, boolean push, boolean maps) {}
  /** FR-066. users: counts by role plus total and deactivated; bookings: counts by status plus total. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record SystemSummary(int days, String from, String to, Map<String, Integer> users, int facilities, int courts,
                              Map<String, Integer> bookings, BigDecimal paidValue, List<FacilityRank> topFacilities,
                              List<HourCount> peak, Services services) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record AdminPerson(Long userId, String fullName, String email) {}
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record AdminCourt(Long courtId, String courtName, String sportType, boolean isIndoor) {}
  /** FR-065: a facility as the system administrator sees it. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record AdminFacility(Long facilityId, String name, String phone, String address, String city, double latitude, double longitude,
                              boolean geocoded, Instant createdAt, AdminPerson admin, List<AdminCourt> courts,
                              @com.fasterxml.jackson.annotation.JsonProperty("bookings_30d") int bookings30d) {}

  private final FacilityRepository facilities; private final CourtRepository courts; private final BookingRepository bookings;
  private final PaymentRepository payments; private final TimeSlotRepository slots; private final UserRepository users; private final AppClock clock;
  private final PaymentService paymentService; private final WeatherService weather; private final PushService push;

  public ReportService(FacilityRepository facilities, CourtRepository courts, BookingRepository bookings, PaymentRepository payments,
                       TimeSlotRepository slots, UserRepository users, AppClock clock, PaymentService paymentService, WeatherService weather, PushService push){
    this.facilities = facilities; this.courts = courts; this.bookings = bookings; this.payments = payments; this.slots = slots;
    this.users = users; this.clock = clock; this.paymentService = paymentService; this.weather = weather; this.push = push;
  }

  // ---------- facility administrator ----------

  @Transactional(readOnly = true)
  public FacilityReport facilityReport(User admin, int days, Long facilityId){
    int d = checkDays(days);
    LocalDate to = clock.today(), from = to.minusDays(d - 1);
    List<Facility> mine = facilities.findByAdminOrderByIdAsc(admin);
    if (facilityId != null) {
      mine = mine.stream().filter(f -> f.getId().equals(facilityId)).toList();
      if (mine.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Facility not found.");   // not theirs: same as missing
    }
    Set<Long> ids = mine.stream().map(Facility::getId).collect(Collectors.toSet());
    List<Booking> list = bookings.findByFacilityAdmin(admin).stream()
      .filter(b -> ids.contains(b.getCourt().getFacility().getId()) && !b.getSlotDate().isBefore(from) && !b.getSlotDate().isAfter(to)).toList();
    Map<Booking.Status, Long> byStatus = list.stream().collect(Collectors.groupingBy(Booking::getStatus, Collectors.counting()));
    List<Booking> confirmed = list.stream().filter(b -> b.getStatus() == Booking.Status.CONFIRMED).toList();

    BigDecimal paid = BigDecimal.ZERO, refund = BigDecimal.ZERO;
    if (!list.isEmpty()) {
      Map<Long, Payment> latest = new HashMap<>();
      payments.findForBookings(list).forEach(p -> latest.putIfAbsent(p.getBooking().getId(), p));
      for (Payment p : latest.values()) {
        if (p.getStatus() == Payment.Status.PAID && p.getBooking().getStatus() == Booking.Status.CONFIRMED) paid = paid.add(p.getAmount());
        if (p.getStatus() == Payment.Status.REFUND_DUE) refund = refund.add(p.getAmount());
      }
    }
    int booked = 0, bookable = 0;
    if (!mine.isEmpty()) for (Object[] row : slots.countStatusInRange(mine, from, to)) {
      TimeSlot.Status s = (TimeSlot.Status) row[0]; int n = ((Long) row[1]).intValue();
      if (s != TimeSlot.Status.BLOCKED) bookable += n;
      if (s == TimeSlot.Status.BOOKED) booked += n;
    }
    Map<Long, Integer> perCourt = new HashMap<>();
    confirmed.forEach(b -> perCourt.merge(b.getCourt().getId(), 1, Integer::sum));
    List<CourtCount> byCourt = mine.stream().flatMap(f -> courts.findActiveByFacility(f.getId()).stream())
      .map(c -> new CourtCount(c.getId(), c.getCourtName(), c.getFacility().getName(), perCourt.getOrDefault(c.getId(), 0)))
      .sorted(Comparator.comparingInt(CourtCount::count).reversed().thenComparing(CourtCount::courtName)).toList();

    return new FacilityReport(d, from.toString(), to.toString(), list.size(), count(byStatus, Booking.Status.CONFIRMED),
      count(byStatus, Booking.Status.CANCELLED), count(byStatus, Booking.Status.EXPIRED), count(byStatus, Booking.Status.PENDING),
      paid, refund, bookable == 0 ? 0 : Math.round(booked * 1000.0 / bookable) / 1000.0, booked, bookable, peak(confirmed), byCourt);
  }

  // ---------- system administrator ----------

  @Transactional(readOnly = true)
  public SystemSummary systemSummary(int days){
    int d = checkDays(days);
    LocalDate to = clock.today(), from = to.minusDays(d - 1);
    List<User> all = users.findAll();
    Map<String, Integer> u = new LinkedHashMap<>();
    u.put("total", all.size());
    for (Role r : Role.values()) u.put(r.name(), (int) all.stream().filter(x -> x.getRole() == r).count());
    u.put("deactivated", (int) all.stream().filter(x -> !x.isActive()).count());

    List<Facility> facs = facilities.findAllByOrderByNameAsc();
    int courtCount = facs.isEmpty() ? 0 : courts.countActiveByFacility(facs).stream().mapToInt(r -> ((Long) r[1]).intValue()).sum();

    List<Booking> list = bookings.findInRange(from, to);
    Map<String, Integer> b = new LinkedHashMap<>();
    b.put("total", list.size());
    for (Booking.Status s : Booking.Status.values()) b.put(s.name(), (int) list.stream().filter(x -> x.getStatus() == s).count());
    List<Booking> confirmed = list.stream().filter(x -> x.getStatus() == Booking.Status.CONFIRMED).toList();
    BigDecimal paid = BigDecimal.ZERO;
    if (!confirmed.isEmpty()) {
      Map<Long, Payment> latest = new HashMap<>();
      payments.findForBookings(confirmed).forEach(p -> latest.putIfAbsent(p.getBooking().getId(), p));
      paid = latest.values().stream().filter(p -> p.getStatus() == Payment.Status.PAID).map(Payment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    Map<Facility, Long> perFacility = confirmed.stream().collect(Collectors.groupingBy(x -> x.getCourt().getFacility(), Collectors.counting()));
    List<FacilityRank> top = perFacility.entrySet().stream()
      .sorted(Map.Entry.<Facility, Long>comparingByValue().reversed().thenComparing(e -> e.getKey().getName()))
      .limit(5).map(e -> new FacilityRank(e.getKey().getId(), e.getKey().getName(), e.getValue().intValue())).toList();

    return new SystemSummary(d, from.toString(), to.toString(), u, facs.size(), courtCount, b, paid, top, peak(confirmed),
      new Services(paymentService.enabled(), weather.configured(), push.enabled(), true));
  }

  /** FR-065: every facility with its administrator, active courts and confirmed bookings in the last 30 days. */
  @Transactional(readOnly = true)
  public List<AdminFacility> allFacilities(){
    LocalDate to = clock.today(), from = to.minusDays(29);
    Map<Long, Long> last30 = bookings.findInRange(from, to).stream().filter(b -> b.getStatus() == Booking.Status.CONFIRMED)
      .collect(Collectors.groupingBy(b -> b.getCourt().getFacility().getId(), Collectors.counting()));
    return facilities.findAllByOrderByNameAsc().stream().map(f -> {
      User a = f.getAdmin();
      List<AdminCourt> cs = courts.findActiveByFacility(f.getId()).stream()
        .map(c -> new AdminCourt(c.getId(), c.getCourtName(), c.getSportType(), c.isIndoor())).toList();
      return new AdminFacility(f.getId(), f.getName(), f.getPhone(), f.getAddress(), f.getCity(), f.getLatitude(), f.getLongitude(),
        f.isGeocoded(), f.getCreatedAt(), a == null ? null : new AdminPerson(a.getId(), a.getFullName(), a.getEmail()), cs,
        last30.getOrDefault(f.getId(), 0L).intValue());
    }).toList();
  }

  // ---------- helpers ----------

  /** FR-062: confirmed bookings by start hour, every hour from 6 AM to 9 PM (and any outside that range that occur). */
  static List<HourCount> peak(List<Booking> confirmed){
    Map<Integer, Integer> byHour = new TreeMap<>();
    for (int h = MIN_HOUR; h <= MAX_HOUR; h++) byHour.put(h, 0);
    confirmed.forEach(b -> byHour.merge(b.getStartTime().getHour(), 1, Integer::sum));
    return byHour.entrySet().stream().map(e -> new HourCount(e.getKey(), e.getValue())).toList();
  }

  private static int count(Map<Booking.Status, Long> m, Booking.Status s){ return m.getOrDefault(s, 0L).intValue(); }

  private static int checkDays(int days){
    if (days != 7 && days != 30 && days != 90) throw new ApiException(HttpStatus.BAD_REQUEST, "days", "Choose 7, 30 or 90 days.");
    return days;
  }
}
