package com.courtconnect;
import org.springframework.data.jpa.repository.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification,Long> {
  org.springframework.data.domain.Page<Notification> findByUserOrderBySentAtDescIdDesc(User user, org.springframework.data.domain.Pageable page);
  org.springframework.data.domain.Page<Notification> findByUserAndReadAtIsNullOrderBySentAtDescIdDesc(User user, org.springframework.data.domain.Pageable page);
  long countByUserAndReadAtIsNull(User user);
  Optional<Notification> findByIdAndUser(Long id, User user);
  @Modifying @Query("update Notification n set n.readAt = :now where n.user = :user and n.readAt is null")
  int markAllRead(User user, Instant now);
}
