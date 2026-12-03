package com.courtconnect;
import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * FR-055: a browser's Firebase Cloud Messaging token, stored when the user allows notifications on that device.
 * A user can have several (phone, laptop…). Removed on sign-out from that device, on a password change or reset,
 * and when Firebase reports it is no longer valid.
 */
@Entity @Table(name="push_token", indexes=@Index(name="idx_push_token_user", columnList="user_id"))
public class PushToken {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
  @ManyToOne(optional=false, fetch=FetchType.LAZY) @JoinColumn(name="user_id", nullable=false) private User user;
  @Column(nullable=false, unique=true, length=512) private String token;
  /** Browser description, so the user can tell devices apart (no other device data is stored). */
  @Column(name="device", length=120) private String device;
  @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt = Instant.now();
  @Column(name="last_seen_at", nullable=false) private Instant lastSeenAt = Instant.now();

  protected PushToken(){}
  public PushToken(User user, String token, String device){ this.user = user; this.token = token; this.device = device; }

  public Long getId(){ return id; }
  public User getUser(){ return user; } public void setUser(User v){ user = v; }
  public String getToken(){ return token; }
  public String getDevice(){ return device; } public void setDevice(String v){ device = v; }
  public Instant getCreatedAt(){ return createdAt; }
  public Instant getLastSeenAt(){ return lastSeenAt; } public void touch(Instant at){ lastSeenAt = at; }
}

interface PushTokenRepository extends JpaRepository<PushToken, Long> {
  Optional<PushToken> findByToken(String token);
  List<PushToken> findByUserOrderByLastSeenAtDesc(User user);
  long countByUser(User user);
  @Query("select t.token from PushToken t where t.user.id = :userId") List<String> findTokensOfUser(Long userId);
  @Modifying @Query("delete from PushToken t where t.user = :user") int deleteByUser(User user);
  @Modifying @Query("delete from PushToken t where t.token in :tokens") int deleteByTokenIn(Collection<String> tokens);
}
