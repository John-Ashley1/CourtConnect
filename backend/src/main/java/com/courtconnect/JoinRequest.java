package com.courtconnect;
import jakarta.persistence.*;
import java.time.Instant;

/** A player's request to join an open game (FR-044); the host approves or declines it (FR-045). One per player per game. */
@Entity @Table(name="join_request",
  uniqueConstraints=@UniqueConstraint(name="uk_join_request_game_player", columnNames={"game_id", "player_id"}),
  indexes=@Index(name="idx_join_request_player", columnList="player_id"))
public class JoinRequest {
  public enum Status { PENDING, APPROVED, DECLINED }

  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) @Column(name="id") private Long id;
  @ManyToOne(optional=false, fetch=FetchType.LAZY) @JoinColumn(name="game_id", nullable=false) private OpenGame game;
  @ManyToOne(optional=false, fetch=FetchType.LAZY) @JoinColumn(name="player_id", nullable=false) private User player;
  @Enumerated(EnumType.STRING) @Column(nullable=false, length=10) private Status status = Status.PENDING;
  @Column(name="requested_at", nullable=false, updatable=false) private Instant requestedAt = Instant.now();
  @Column(name="responded_at") private Instant respondedAt;

  protected JoinRequest(){}
  public JoinRequest(OpenGame game, User player){ this.game = game; this.player = player; }

  public Long getId(){ return id; }
  public OpenGame getGame(){ return game; }
  public User getPlayer(){ return player; }
  public Status getStatus(){ return status; }
  public Instant getRequestedAt(){ return requestedAt; }
  public Instant getRespondedAt(){ return respondedAt; }
  public void respond(Status s, Instant at){ status = s; respondedAt = at; }
}
