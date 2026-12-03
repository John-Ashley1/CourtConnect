package com.courtconnect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * FR-050: reminds players before their confirmed bookings – once per booking, app.reminders.lead-minutes before the start
 * (default 2 hours), checked every minute. A booking made less than that before its start is reminded right away.
 * The reminder is an in-app notification and, where the player allowed it, a push message (FR-056).
 */
@Component
public class BookingReminder {
  private static final Logger log = LoggerFactory.getLogger(BookingReminder.class);
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US);
  private final BookingRepository bookings; private final NotificationService notifications; private final AppClock clock; private final long leadMinutes;

  public BookingReminder(BookingRepository bookings, NotificationService notifications, AppClock clock,
                         @Value("${app.reminders.lead-minutes:120}") long leadMinutes){
    this.bookings = bookings; this.notifications = notifications; this.clock = clock; this.leadMinutes = leadMinutes;
  }

  @Scheduled(fixedDelayString="${app.reminders.check-ms:60000}", initialDelay=20000)
  @Transactional
  public int run(){
    LocalDateTime now = clock.localNow(), until = now.plusMinutes(leadMinutes);
    int sent = 0;
    for (Booking b : bookings.findDueForReminder(now.toLocalDate(), until.toLocalDate())) {
      LocalDateTime start = LocalDateTime.of(b.getSlotDate(), b.getStartTime());
      if (start.isBefore(now) || start.isAfter(until)) continue;   // already started, or not yet within the reminder window
      String day = b.getSlotDate().equals(now.toLocalDate()) ? "today" : "tomorrow";
      notifications.send(b.getPlayer(), Notification.Type.REMINDER, "Reminder: " + b.getCourt().getCourtName() + " at " + b.getCourt().getFacility().getName()
        + " starts at " + b.getStartTime().format(TIME) + " " + day + " (" + b.getQrCode() + "). Show your QR code when you arrive.");
      b.setReminderSentAt(clock.now());
      sent++;
    }
    if (sent > 0) log.info("Reminders sent for {} booking(s).", sent);
    return sent;
  }
}
