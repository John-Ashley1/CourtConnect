package com.courtconnect;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Find Players (FR-041 – FR-047, FR-051).
 *  - A player posts an open game: title, sport, start, duration, location, players needed (incl. the host), skill level.
 *  - Other players see upcoming games that aren't closed and request to join (one request per game); the host is notified.
 *  - The host approves or declines; approving the last spot makes the game FULL. The requester is notified either way.
 *  - The host can close a game: pending requests are declined, everyone involved is notified.
 * Players only see each other's names, never contact details.
 */
@Service
public class GameService {
  static final List<String> SKILLS = List.of("Any level", "Beginner", "Intermediate", "Advanced");
  static final int MAX_DAYS_AHEAD = 60;
  private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.US);

  // ---------- DTOs ----------
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record GameRequest(
    @NotBlank(message="Give your game a short title.") @Size(max=60, message="Keep the title under 60 characters.") String title,
    @NotBlank(message="Choose a sport.") String sportType,
    @NotNull(message="Choose a date and start time.") Instant gameSchedule,
    @NotNull(message="Choose how long you'll play.") @Min(value=30, message="Play for at least 30 minutes.") @Max(value=480, message="Keep it to 8 hours or less.") Integer durationMinutes,
    @NotBlank(message="Choose where you'll play.") @Size(max=160, message="Keep the location under 160 characters.") String location,
    /** Optional: one of CourtConnect's courts. Then the location label and directions come from that court's facility. */
    Long courtId,
    @NotNull(message="Enter a number from 2 to 30.") @Min(value=2, message="Enter a number from 2 to 30.") @Max(value=30, message="Enter a number from 2 to 30.") Integer maxPlayers,
    String skillLevel) {}

  public record RespondRequest(@NotBlank(message="Choose APPROVED or DECLINED.") String status) {}

  /** Name only: other players never get an email or phone number. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record PlayerDto(Long userId, String fullName) { static PlayerDto of(User u){ return new PlayerDto(u.getId(), u.getFullName()); } }

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record RequestDto(Long requestId, String status, Instant requestedAt, Instant respondedAt, PlayerDto player) {
    static RequestDto of(JoinRequest r){ return new RequestDto(r.getId(), r.getStatus().name(), r.getRequestedAt(), r.getRespondedAt(), PlayerDto.of(r.getPlayer())); }
  }

  /** Where the game is, for directions: the facility of the court the host picked (null for "Other location" games). */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record PlaceDto(Long courtId, String facilityName, String address, double latitude, double longitude) {
    static PlaceDto of(Court c){
      if (c == null) return null;
      Facility f = c.getFacility();
      return new PlaceDto(c.getId(), f.getName(), f.getAddress(), f.getLatitude(), f.getLongitude());
    }
  }

  /** my_request: the signed-in player's request (browse); join_requests: all requests (host's own games only). */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class) @JsonInclude(JsonInclude.Include.ALWAYS)
  public record GameDto(Long gameId, String title, String sportType, Instant gameSchedule, int durationMinutes, String location,
                        int maxPlayers, int playersJoined, String skillLevel, String status, boolean started, PlayerDto creator,
                        RequestDto myRequest, List<RequestDto> joinRequests, PlaceDto place) {}

  /** A request the signed-in player sent, with its game. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record MyRequestDto(Long requestId, String status, Instant requestedAt, Instant respondedAt, GameDto game) {}

  // ---------- service ----------
  private final OpenGameRepository games; private final JoinRequestRepository requests;
  private final NotificationService notifications; private final AppClock clock; private final CourtService courts;
  public GameService(OpenGameRepository games, JoinRequestRepository requests, NotificationService notifications, AppClock clock, CourtService courts){
    this.games = games; this.requests = requests; this.notifications = notifications; this.clock = clock; this.courts = courts; }

  /** FR-041, FR-042, FR-047. */
  @Transactional
  public GameDto create(User host, GameRequest r){
    String sport = CourtService.SPORTS.stream().filter(s -> s.equalsIgnoreCase(r.sportType().trim())).findFirst()
      .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "sport_type", "Choose one of: " + String.join(", ", CourtService.SPORTS) + "."));
    String skill = r.skillLevel() == null || r.skillLevel().isBlank() ? "Any level"
      : SKILLS.stream().filter(s -> s.equalsIgnoreCase(r.skillLevel().trim())).findFirst()
        .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "skill_level", "Choose " + String.join(", ", SKILLS) + "."));
    Instant now = clock.now();
    if (!r.gameSchedule().isAfter(now)) throw new ApiException(HttpStatus.BAD_REQUEST, "game_schedule", "That start time has already passed. Pick a later time.");
    if (r.gameSchedule().isAfter(now.plus(Duration.ofDays(MAX_DAYS_AHEAD))))
      throw new ApiException(HttpStatus.BAD_REQUEST, "game_schedule", "Games can be posted up to " + MAX_DAYS_AHEAD + " days ahead.");
    Court court = null;
    String location = r.location().trim();
    if (r.courtId() != null) {
      court = courts.active(r.courtId());   // 404 if the court doesn't exist or was removed
      if (!court.getSportType().equalsIgnoreCase(sport))
        throw new ApiException(HttpStatus.BAD_REQUEST, "location", "That court is for " + court.getSportType() + ". Pick a " + sport + " court or another location.");
      location = court.getFacility().getName() + " · " + court.getCourtName();
    }
    OpenGame g = new OpenGame();
    g.setCourt(court);
    g.setCreator(host); g.setTitle(r.title().trim()); g.setSportType(sport); g.setGameSchedule(r.gameSchedule());
    g.setDurationMinutes(r.durationMinutes()); g.setLocation(location); g.setMaxPlayers(r.maxPlayers()); g.setSkillLevel(skill);
    games.save(g);
    return hostView(g, List.of());
  }

  /** FR-043, FR-046: other players' upcoming games (status OPEN only when asked), with my request if any. */
  @Transactional(readOnly = true)
  public List<GameDto> browse(User me, String sport, String status){
    OpenGame.Status only = parseStatus(status);
    List<OpenGame> list = games.findUpcomingForOthers(me, clock.now()).stream()
      .filter(g -> sport == null || sport.isBlank() || g.getSportType().equalsIgnoreCase(sport.trim()))
      .filter(g -> only == null || g.getStatus() == only).toList();
    if (list.isEmpty()) return List.of();
    Map<Long, Integer> approved = approvedCounts(list);
    Map<Long, JoinRequest> mine = requests.findMineForGames(me, list).stream().collect(Collectors.toMap(r -> r.getGame().getId(), r -> r));
    return list.stream().map(g -> view(g, approved.getOrDefault(g.getId(), 0), mine.get(g.getId()), null)).toList();
  }

  /** Games the player hosts, each with its join requests: upcoming first (soonest first), then past (latest first). */
  @Transactional(readOnly = true)
  public List<GameDto> hosted(User host){
    List<OpenGame> list = new ArrayList<>(games.findByCreator(host));
    if (list.isEmpty()) return List.of();
    Instant now = clock.now();
    list.sort(Comparator.comparing((OpenGame g) -> !g.getGameSchedule().isAfter(now))
      .thenComparing(g -> g.getGameSchedule().isAfter(now) ? g.getGameSchedule().toEpochMilli() : -g.getGameSchedule().toEpochMilli()));
    Map<Long, List<JoinRequest>> byGame = requests.findForGames(list).stream().collect(Collectors.groupingBy(r -> r.getGame().getId()));
    return list.stream().map(g -> hostView(g, byGame.getOrDefault(g.getId(), List.of()))).toList();
  }

  /** Requests the player has sent, newest first. */
  @Transactional(readOnly = true)
  public List<MyRequestDto> myRequests(User me){
    List<JoinRequest> list = requests.findByPlayer(me);
    if (list.isEmpty()) return List.of();
    Map<Long, Integer> approved = approvedCounts(list.stream().map(JoinRequest::getGame).distinct().toList());
    return list.stream().map(r -> new MyRequestDto(r.getId(), r.getStatus().name(), r.getRequestedAt(), r.getRespondedAt(),
      view(r.getGame(), approved.getOrDefault(r.getGame().getId(), 0), null, null))).toList();
  }

  /** FR-044, FR-051: request to join; the host is notified. */
  @Transactional
  public RequestDto requestToJoin(User me, Long gameId){
    OpenGame g = games.lockById(gameId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Game not found."));
    if (g.getCreator().getId().equals(me.getId())) throw new ApiException(HttpStatus.CONFLICT, "You host this game, so you're already in it.");
    if (!g.getGameSchedule().isAfter(clock.now())) throw new ApiException(HttpStatus.CONFLICT, "This game has already started.");
    if (g.getStatus() == OpenGame.Status.CLOSED) throw new ApiException(HttpStatus.CONFLICT, "The host closed this game.");
    if (g.getStatus() == OpenGame.Status.FULL) throw new ApiException(HttpStatus.CONFLICT, "This game is full.");
    Optional<JoinRequest> existing = requests.findByGameAndPlayer(g, me);
    if (existing.isPresent()) throw new ApiException(HttpStatus.CONFLICT, switch (existing.get().getStatus()) {
      case PENDING -> "You've already asked to join. The host hasn't answered yet.";
      case APPROVED -> "You're already in this game.";
      case DECLINED -> "The host declined your request for this game.";
    });
    JoinRequest r;
    try { r = requests.saveAndFlush(new JoinRequest(g, me)); }
    catch (DataIntegrityViolationException e) { throw new ApiException(HttpStatus.CONFLICT, "You've already asked to join this game."); }
    notifications.send(g.getCreator(), Notification.Type.GAME,
      me.getFullName() + " wants to join your game \"" + g.getTitle() + "\" (" + when(g) + "). Review it in My games.");
    return RequestDto.of(r);
  }

  /** FR-045: the host approves or declines a pending request; returns the updated game. */
  @Transactional
  public GameDto respond(User host, Long requestId, String statusText){
    JoinRequest.Status s;
    try { s = JoinRequest.Status.valueOf(statusText.trim().toUpperCase(Locale.ROOT)); }
    catch (Exception e) { s = null; }
    if (s == null || s == JoinRequest.Status.PENDING) throw new ApiException(HttpStatus.BAD_REQUEST, "status", "Choose APPROVED or DECLINED.");
    JoinRequest r = requests.findById(requestId).filter(x -> x.getGame().getCreator().getId().equals(host.getId()))
      .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Join request not found."));
    OpenGame g = games.lockById(r.getGame().getId()).orElseThrow();
    if (r.getStatus() != JoinRequest.Status.PENDING)
      throw new ApiException(HttpStatus.CONFLICT, "You already " + r.getStatus().name().toLowerCase(Locale.ROOT) + " this request.");
    if (g.getStatus() == OpenGame.Status.CLOSED) throw new ApiException(HttpStatus.CONFLICT, "This game is closed.");
    if (!g.getGameSchedule().isAfter(clock.now())) throw new ApiException(HttpStatus.CONFLICT, "This game has already started.");
    if (s == JoinRequest.Status.APPROVED && 1 + requests.countApproved(g) >= g.getMaxPlayers())
      throw new ApiException(HttpStatus.CONFLICT, "The game is full. You can't approve more players.");
    r.respond(s, clock.now());
    requests.flush();   // so the count below includes this approval
    if (1 + requests.countApproved(g) >= g.getMaxPlayers()) g.setStatus(OpenGame.Status.FULL);
    notifications.send(r.getPlayer(), Notification.Type.GAME, s == JoinRequest.Status.APPROVED
      ? host.getFullName() + " approved your request. You're in \"" + g.getTitle() + "\" (" + when(g) + ", " + g.getLocation() + ")."
      : host.getFullName() + " declined your request to join \"" + g.getTitle() + "\" (" + when(g) + ").");
    return hostView(g, requests.findForGames(List.of(g)));
  }

  /** The host closes a game: no more requests; pending ones are declined; approved players are told. */
  @Transactional
  public GameDto close(User host, Long gameId){
    OpenGame g = games.lockById(gameId).filter(x -> x.getCreator().getId().equals(host.getId()))
      .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Game not found."));
    if (g.getStatus() == OpenGame.Status.CLOSED) throw new ApiException(HttpStatus.CONFLICT, "This game is already closed.");
    Instant now = clock.now();
    g.close(now);
    List<JoinRequest> list = requests.findForGames(List.of(g));
    for (JoinRequest r : list) {
      if (r.getStatus() == JoinRequest.Status.PENDING) {
        r.respond(JoinRequest.Status.DECLINED, now);
        notifications.send(r.getPlayer(), Notification.Type.GAME, host.getFullName() + " closed \"" + g.getTitle() + "\" (" + when(g) + "), so your request was declined.");
      } else if (r.getStatus() == JoinRequest.Status.APPROVED) {
        notifications.send(r.getPlayer(), Notification.Type.GAME, host.getFullName() + " closed \"" + g.getTitle() + "\" (" + when(g) + "). Check with them whether the game is still on.");
      }
    }
    return hostView(g, list);
  }

  // ---------- helpers ----------

  private GameDto hostView(OpenGame g, List<JoinRequest> reqs){
    int approved = (int) reqs.stream().filter(r -> r.getStatus() == JoinRequest.Status.APPROVED).count();
    return view(g, approved, null, reqs.stream().map(RequestDto::of).toList());
  }

  private GameDto view(OpenGame g, int approved, JoinRequest mine, List<RequestDto> all){
    return new GameDto(g.getId(), g.getTitle(), g.getSportType(), g.getGameSchedule(), g.getDurationMinutes(), g.getLocation(),
      g.getMaxPlayers(), 1 + approved, g.getSkillLevel(), g.getStatus().name(), !g.getGameSchedule().isAfter(clock.now()),
      PlayerDto.of(g.getCreator()), mine == null ? null : RequestDto.of(mine), all, PlaceDto.of(g.getCourt()));
  }

  private Map<Long, Integer> approvedCounts(List<OpenGame> list){
    Map<Long, Integer> out = new HashMap<>();
    requests.findForGames(list).stream().filter(r -> r.getStatus() == JoinRequest.Status.APPROVED)
      .forEach(r -> out.merge(r.getGame().getId(), 1, Integer::sum));
    return out;
  }

  private static OpenGame.Status parseStatus(String s){
    if (s == null || s.isBlank()) return null;
    try { return OpenGame.Status.valueOf(s.trim().toUpperCase(Locale.ROOT)); }
    catch (IllegalArgumentException e) { throw new ApiException(HttpStatus.BAD_REQUEST, "Unknown game status: " + s); }
  }

  private String when(OpenGame g){ return g.getGameSchedule().atZone(clock.zone()).format(WHEN); }
}
