package com.courtconnect;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * An open game posted by a player to find others to play with (FR-041 – FR-047).
 * players_joined = the host + approved join requests. Status: OPEN (accepting requests) → FULL (no spots left) or
 * CLOSED (the host closed it). A game that has started no longer accepts requests whatever its status.
 */
@Entity @Table(name="open_game", indexes=@Index(name="idx_open_game_schedule", columnList="game_schedule"))
public class OpenGame {
  public enum Status { OPEN, FULL, CLOSED }

  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) @Column(name="id") private Long id;
  @ManyToOne(optional=false, fetch=FetchType.LAZY) @JoinColumn(name="creator_id", nullable=false) private User creator;
  @Column(nullable=false, length=60) private String title;
  @Column(name="sport_type", nullable=false, length=30) private String sportType;
  /** Start of the game (FR-042 schedule). */
  @Column(name="game_schedule", nullable=false) private Instant gameSchedule;
  @Column(name="duration_minutes", nullable=false) private int durationMinutes;
  @Column(nullable=false, length=160) private String location;
  /** The court the game is at, when the host picked one of CourtConnect's courts (null for "Other location"). Gives players directions. */
  @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="court_id") private Court court;
  /** Players needed, including the host (FR-042). */
  @Column(name="max_players", nullable=false) private int maxPlayers;
  /** FR-047: Any level, Beginner, Intermediate, Advanced. */
  @Column(name="skill_level", nullable=false, length=20) private String skillLevel;
  @Enumerated(EnumType.STRING) @Column(nullable=false, length=10) private Status status = Status.OPEN;
  @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt = Instant.now();
  @Column(name="closed_at") private Instant closedAt;

  public Long getId(){ return id; }
  public User getCreator(){ return creator; } public void setCreator(User v){ creator=v; }
  public String getTitle(){ return title; } public void setTitle(String v){ title=v; }
  public String getSportType(){ return sportType; } public void setSportType(String v){ sportType=v; }
  public Instant getGameSchedule(){ return gameSchedule; } public void setGameSchedule(Instant v){ gameSchedule=v; }
  public int getDurationMinutes(){ return durationMinutes; } public void setDurationMinutes(int v){ durationMinutes=v; }
  public String getLocation(){ return location; } public void setLocation(String v){ location=v; }
  public Court getCourt(){ return court; } public void setCourt(Court v){ court=v; }
  public int getMaxPlayers(){ return maxPlayers; } public void setMaxPlayers(int v){ maxPlayers=v; }
  public String getSkillLevel(){ return skillLevel; } public void setSkillLevel(String v){ skillLevel=v; }
  public Status getStatus(){ return status; } public void setStatus(Status v){ status=v; }
  public Instant getCreatedAt(){ return createdAt; }
  public Instant getClosedAt(){ return closedAt; }
  public void close(Instant at){ status = Status.CLOSED; closedAt = at; }
  public Instant getEndsAt(){ return gameSchedule.plusSeconds(durationMinutes * 60L); }
}
