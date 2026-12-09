package com.courtconnect;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * FR-006: system administrators view accounts, assign roles, and activate or deactivate accounts.
 * Rules: never on your own account; there is always at least one active system administrator; a role change or a
 * deactivation ends that person's sessions (and push devices) so the change applies straight away.
 */
@Service
public class AdminService {
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record AdminUserDto(Long userId, String fullName, String email, String phoneNo, String role, String status, Instant createdAt,
                             boolean isMe, int facilities) {}
  public record UserChange(@Size(max=20, message="Choose Player, Facility Administrator or System Administrator.") String role,
                           @Size(max=20, message="Choose ACTIVE or DEACTIVATED.") String status) {}

  private final UserRepository users; private final FacilityRepository facilities; private final PushService push; private final NotificationService notifications;
  public AdminService(UserRepository users, FacilityRepository facilities, PushService push, NotificationService notifications){
    this.users = users; this.facilities = facilities; this.push = push; this.notifications = notifications; }

  @Transactional(readOnly = true)
  public List<AdminUserDto> list(User me){
    return users.findAll(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"))).stream().map(u -> dto(u, me)).toList();
  }

  @Transactional
  public AdminUserDto change(User me, Long userId, UserChange c){
    if (c == null || (blank(c.role()) && blank(c.status()))) throw new ApiException(HttpStatus.BAD_REQUEST, "Send a role or a status.");
    User u = users.findById(userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found."));
    if (u.getId().equals(me.getId()))
      throw new ApiException(HttpStatus.CONFLICT, blank(c.status()) ? "You can't change your own role." : "You can't deactivate your own account.");

    Role role = u.getRole();
    if (!blank(c.role())) {
      try { role = Role.valueOf(c.role().trim().toUpperCase(Locale.ROOT)); }
      catch (IllegalArgumentException e) { throw new ApiException(HttpStatus.BAD_REQUEST, "role", "Choose Player, Facility Administrator or System Administrator."); }
    }
    User.Status status = u.getStatus();
    if (!blank(c.status())) {
      try { status = User.Status.valueOf(c.status().trim().toUpperCase(Locale.ROOT)); }
      catch (IllegalArgumentException e) { throw new ApiException(HttpStatus.BAD_REQUEST, "status", "Choose ACTIVE or DEACTIVATED."); }
    }
    // Data integrity: every facility keeps a facility administrator who can manage it (there is no "transfer facility").
    if (u.getRole() == Role.FACILITY_ADMIN && role != Role.FACILITY_ADMIN) {
      int managed = facilities.findByAdminOrderByIdAsc(u).size();
      if (managed > 0) throw new ApiException(HttpStatus.CONFLICT, u.getFullName() + " manages " + managed
        + (managed == 1 ? " facility" : " facilities") + ", so their role can't change. To stop their access, deactivate the account instead.");
    }
    boolean losesAdmin = u.getRole() == Role.SYSTEM_ADMIN && u.isActive() && (role != Role.SYSTEM_ADMIN || status == User.Status.DEACTIVATED);
    if (losesAdmin && activeSystemAdmins() <= 1)
      throw new ApiException(HttpStatus.CONFLICT, "CourtConnect needs at least one active system administrator.");

    boolean roleChanged = role != u.getRole(), deactivated = status == User.Status.DEACTIVATED && u.isActive();
    u.setRole(role); u.setStatus(status);
    if (roleChanged || deactivated) {
      u.invalidateTokens();          // signed out everywhere: the new role (or no access) applies at once
      push.forgetAllDevices(u);
    }
    if (roleChanged && u.isActive())
      notifications.send(u, Notification.Type.CHANGE, "Your CourtConnect account is now a " + label(role) + ". Sign in again to see your new menus.");
    return dto(u, me);
  }

  private long activeSystemAdmins(){ return users.findAll().stream().filter(x -> x.getRole() == Role.SYSTEM_ADMIN && x.isActive()).count(); }

  private AdminUserDto dto(User u, User me){
    int managed = u.getRole() == Role.FACILITY_ADMIN ? facilities.findByAdminOrderByIdAsc(u).size() : 0;
    return new AdminUserDto(u.getId(), u.getFullName(), u.getEmail(), u.getPhoneNo(), u.getRole().name(), u.getStatus().name(),
      u.getCreatedAt(), u.getId().equals(me.getId()), managed);
  }
  private static boolean blank(String s){ return s == null || s.isBlank(); }
  private static String label(Role r){
    return switch (r) { case PLAYER -> "Player"; case FACILITY_ADMIN -> "Facility Administrator"; case SYSTEM_ADMIN -> "System Administrator"; };
  }
}
