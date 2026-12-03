package com.courtconnect;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Open games and join requests (FR-041 – FR-047). */
interface OpenGameRepository extends JpaRepository<OpenGame, Long> {
  /** Games of other players that haven't started yet and aren't closed, soonest first. */
  @Query("select g from OpenGame g join fetch g.creator where g.creator <> :me and g.status <> com.courtconnect.OpenGame.Status.CLOSED "
    + "and g.gameSchedule > :now order by g.gameSchedule asc, g.id asc")
  List<OpenGame> findUpcomingForOthers(User me, Instant now);

  @Query("select g from OpenGame g where g.creator = :creator order by g.gameSchedule desc, g.id desc")
  List<OpenGame> findByCreator(User creator);

  /** Locks the game while a request is answered, so two approvals can't overfill it. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select g from OpenGame g where g.id = :id")
  Optional<OpenGame> lockById(Long id);
}

interface JoinRequestRepository extends JpaRepository<JoinRequest, Long> {
  Optional<JoinRequest> findByGameAndPlayer(OpenGame game, User player);

  @Query("select r from JoinRequest r join fetch r.player where r.game in :games order by r.requestedAt asc, r.id asc")
  List<JoinRequest> findForGames(Collection<OpenGame> games);

  @Query("select r from JoinRequest r where r.player = :player and r.game in :games")
  List<JoinRequest> findMineForGames(User player, Collection<OpenGame> games);

  @Query("select r from JoinRequest r join fetch r.game g join fetch g.creator where r.player = :player order by r.requestedAt desc, r.id desc")
  List<JoinRequest> findByPlayer(User player);

  @Query("select count(r) from JoinRequest r where r.game = :game and r.status = com.courtconnect.JoinRequest.Status.APPROVED")
  int countApproved(OpenGame game);
}
