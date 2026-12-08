package com.courtconnect;
import com.courtconnect.BookingDtos.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/**
 * Notifications (FR-048 – FR-051, FR-057, FR-058). Every notification is saved for the in-app list and, when the user
 * has allowed it on a device, also sent there as a push message through Firebase (FR-055, FR-056) once the change it
 * describes has been saved.
 */
@Service
public class NotificationService {
  private final NotificationRepository repo; private final AppClock clock; private final PushService push;
  public NotificationService(NotificationRepository repo, AppClock clock, PushService push){ this.repo = repo; this.clock = clock; this.push = push; }

  /** Joins the caller's transaction, so a notification (and its push) happens only if the change it describes is saved. */
  @Transactional
  public void send(User to, Notification.Type type, String message){
    if (to == null) return;
    String text = message.length() > 500 ? message.substring(0, 497) + "…" : message;
    repo.save(new Notification(to, type, text));
    push.push(to, title(type), text, link(to, type), type.name().toLowerCase());
  }

  @Transactional(readOnly=true)
  public Paging.PageDto<NotificationDto> list(User me, boolean unreadOnly, Integer page, Integer size){
    var r = Paging.request(page, size, org.springframework.data.domain.Sort.unsorted());
    return Paging.PageDto.of(unreadOnly ? repo.findByUserAndReadAtIsNullOrderBySentAtDescIdDesc(me, r) : repo.findByUserOrderBySentAtDescIdDesc(me, r), NotificationDto::of);
  }

  @Transactional(readOnly=true)
  public long unread(User me){ return repo.countByUserAndReadAtIsNull(me); }

  @Transactional
  public NotificationDto markRead(User me, Long id){
    Notification n = repo.findByIdAndUser(id, me).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Notification not found."));
    n.markRead(clock.now());
    return NotificationDto.of(n);
  }

  @Transactional
  public void markAllRead(User me){ repo.markAllRead(me, clock.now()); }

  // ---------- push wording ----------

  static String title(Notification.Type type){
    return switch (type) {
      case BOOKING -> "Booking update";
      case CANCELLED -> "Booking cancelled";
      case REMINDER -> "Booking reminder";
      case PAYMENT -> "Payment update";
      case GAME -> "Find Players";
      case CHANGE -> "Schedule change";
    };
  }

  /** Where tapping the push opens the app. */
  static String link(User to, Notification.Type type){
    String base = to.getRole() == Role.FACILITY_ADMIN ? "/facility" : to.getRole() == Role.SYSTEM_ADMIN ? "/admin" : "/player";
    if (to.getRole() == Role.PLAYER) {
      return switch (type) {
        case BOOKING, CANCELLED, REMINDER, CHANGE -> "/player/bookings";
        case PAYMENT -> "/player/payments";
        case GAME -> "/player/my-games";
      };
    }
    if (to.getRole() == Role.FACILITY_ADMIN) return type == Notification.Type.GAME ? base : "/facility/bookings";
    return base;
  }
}
