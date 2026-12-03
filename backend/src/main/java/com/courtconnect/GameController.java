package com.courtconnect;
import com.courtconnect.GameService.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** Find Players (FR-041 – FR-047): players only. */
@RestController @PreAuthorize("hasRole('PLAYER')")
public class GameController {
  private final GameService games;
  public GameController(GameService games){ this.games = games; }

  /** Other players' upcoming games. GET /api/games?sport=&status=OPEN */
  @GetMapping("/api/games")
  public List<GameDto> browse(@AuthenticationPrincipal User me, @RequestParam(required=false) String sport, @RequestParam(required=false) String status){
    return games.browse(me, sport, status);
  }

  /** Games I host, with their join requests. */
  @GetMapping("/api/games/mine")
  public List<GameDto> hosted(@AuthenticationPrincipal User me){ return games.hosted(me); }

  @PostMapping("/api/games") @ResponseStatus(HttpStatus.CREATED)
  public GameDto create(@AuthenticationPrincipal User me, @Valid @RequestBody GameRequest r){ return games.create(me, r); }

  @PostMapping("/api/games/{gameId}/join-requests") @ResponseStatus(HttpStatus.CREATED)
  public RequestDto join(@AuthenticationPrincipal User me, @PathVariable Long gameId){ return games.requestToJoin(me, gameId); }

  @PostMapping("/api/games/{gameId}/close")
  public GameDto close(@AuthenticationPrincipal User me, @PathVariable Long gameId){ return games.close(me, gameId); }

  /** Requests I've sent. */
  @GetMapping("/api/join-requests/mine")
  public List<MyRequestDto> myRequests(@AuthenticationPrincipal User me){ return games.myRequests(me); }

  /** Host: { "status": "APPROVED" | "DECLINED" }. */
  @PatchMapping("/api/join-requests/{requestId}")
  public GameDto respond(@AuthenticationPrincipal User me, @PathVariable Long requestId, @Valid @RequestBody RespondRequest r){
    return games.respond(me, requestId, r.status());
  }
}
