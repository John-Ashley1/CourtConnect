package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Find Players (FR-041 – FR-047, FR-051): posting, browsing, joining, approving/declining, Full, closing, roles. */
@SpringBootTest @AutoConfigureMockMvc
class GameTest {
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder;
  @Autowired JwtService jwt; @Autowired OpenGameRepository games; @Autowired FacilityRepository facilities; @Autowired CourtRepository courts;

  String host, p2, p3, p4, admin, hostName, p2Name; String sport;

  @BeforeEach void setUp(){
    String n = UUID.randomUUID().toString().substring(0, 6);
    User h = user("gh-" + n, Role.PLAYER), two = user("g2-" + n, Role.PLAYER);
    hostName = h.getFullName(); p2Name = two.getFullName();
    host = jwt.generate(h); p2 = jwt.generate(two); p3 = jwt.generate(user("g3-" + n, Role.PLAYER)); p4 = jwt.generate(user("g4-" + n, Role.PLAYER));
    admin = jwt.generate(user("ga-" + n, Role.FACILITY_ADMIN));
    sport = "Volleyball";
  }

  Map<String, Object> game(String title, int max, Instant start){
    Map<String, Object> m = new HashMap<>(Map.of("title", title, "sport_type", sport, "game_schedule", start.toString(), "duration_minutes", 120,
      "location", "Lahug Covered Court · Main Court", "max_players", max, "skill_level", "Intermediate"));
    return m;
  }
  Instant inDays(int d){ return Instant.now().plus(Duration.ofDays(d)); }

  @Test void postAndValidate() throws Exception {
    JsonNode g = body(call("POST", "/api/games", host, game("Volleyball 6s", 6, inDays(2))).andExpect(status().isCreated()));
    assertThat(g.get("status").asText()).isEqualTo("OPEN");
    assertThat(g.get("players_joined").asInt()).isEqualTo(1);
    assertThat(g.get("skill_level").asText()).isEqualTo("Intermediate");
    assertThat(g.get("creator").get("full_name").asText()).isEqualTo(hostName);
    assertThat(g.get("creator").has("email")).isFalse();

    Map<String, Object> bad = game("x", 6, inDays(2));
    bad.put("game_schedule", Instant.now().minusSeconds(60).toString());
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.game_schedule").value(containsString("already passed")));
    bad.put("game_schedule", inDays(61).toString());
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.game_schedule").exists());
    bad = game("x", 1, inDays(2));
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.max_players").exists());
    bad = game("", 6, inDays(2));
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.title").exists());
    bad = game("x", 6, inDays(2)); bad.put("sport_type", "Chess");
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sport_type").exists());
    bad = game("x", 6, inDays(2)); bad.put("skill_level", "Pro");
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.skill_level").exists());
    bad = game("x", 6, inDays(2)); bad.put("duration_minutes", 10);
    call("POST", "/api/games", host, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.duration_minutes").exists());
    // Only players
    call("POST", "/api/games", admin, game("Admin game", 4, inDays(2))).andExpect(status().isForbidden());
    call("GET", "/api/games", admin, null).andExpect(status().isForbidden());
    mvc.perform(get("/api/games")).andExpect(status().isUnauthorized());
  }

  /** A game at one of CourtConnect's courts carries that facility's position, so joined players get directions. */
  @Test void gameAtACourtHasAPlaceForDirections() throws Exception {
    User fa = user("gf-" + UUID.randomUUID().toString().substring(0, 6), Role.FACILITY_ADMIN);
    Facility f = new Facility(); f.setAdmin(fa); f.setName("Lahug Hub"); f.setPhone("09171234567"); f.setCity("Cebu City");
    f.setAddress("Gorordo Ave, Cebu City"); f.setLatitude(10.3302); f.setLongitude(123.8978); facilities.save(f);
    Court c = new Court(); c.setFacility(f); c.setCourtName("Court 1"); c.setSportType("Volleyball"); c.setRentalRate(new java.math.BigDecimal("300")); courts.save(c);

    Map<String, Object> m = game("At a court", 6, inDays(2));
    m.put("court_id", c.getId()); m.put("location", "anything the browser sent");
    JsonNode g = body(call("POST", "/api/games", host, m).andExpect(status().isCreated()));
    assertThat(g.get("location").asText()).isEqualTo("Lahug Hub · Court 1");   // label comes from the court, not the browser
    assertThat(g.get("place").get("latitude").asDouble()).isEqualTo(10.3302);
    assertThat(g.get("place").get("longitude").asDouble()).isEqualTo(123.8978);
    assertThat(g.get("place").get("address").asText()).isEqualTo("Gorordo Ave, Cebu City");
    // Joined players see the place too
    long id = g.get("game_id").asLong();
    assertThat(find(body(call("GET", "/api/games", p2, null)), id).get("place").get("facility_name").asText()).isEqualTo("Lahug Hub");

    // A court for another sport is refused; an unknown court is 404; "Other location" games have no place
    Map<String, Object> wrongSport = game("Wrong", 6, inDays(2)); wrongSport.put("sport_type", "Tennis"); wrongSport.put("court_id", c.getId());
    call("POST", "/api/games", host, wrongSport).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.location").exists());
    Map<String, Object> unknown = game("Unknown", 6, inDays(2)); unknown.put("court_id", 999999999L);
    call("POST", "/api/games", host, unknown).andExpect(status().isNotFound());
    assertThat(body(call("POST", "/api/games", host, game("Elsewhere", 6, inDays(2)))).get("place").isNull()).isTrue();
  }

  @Test void browseJoinApproveDeclineAndFull() throws Exception {
    long id = body(call("POST", "/api/games", host, game("Volley 3", 3, inDays(1)))).get("game_id").asLong();
    // The host doesn't see their own game when browsing; others do, with no request yet
    assertThat(ids(body(call("GET", "/api/games", host, null)))).doesNotContain(id);
    JsonNode seen = find(body(call("GET", "/api/games?sport=" + sport, p2, null)), id);
    assertThat(seen.get("my_request").isNull()).isTrue();
    assertThat(ids(body(call("GET", "/api/games?sport=Tennis", p2, null)))).doesNotContain(id);

    // Requests (FR-044) and the host's notification (FR-051)
    JsonNode r2 = body(call("POST", "/api/games/" + id + "/join-requests", p2, null).andExpect(status().isCreated()));
    assertThat(r2.get("status").asText()).isEqualTo("PENDING");
    call("POST", "/api/games/" + id + "/join-requests", p2, null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("already asked")));
    call("POST", "/api/games/" + id + "/join-requests", host, null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("You host this game")));
    long r3 = body(call("POST", "/api/games/" + id + "/join-requests", p3, null)).get("request_id").asLong();
    long r4 = body(call("POST", "/api/games/" + id + "/join-requests", p4, null)).get("request_id").asLong();
    assertThat(body(call("GET", "/api/notifications", host, null)).toString()).contains(p2Name + " wants to join your game \\\"Volley 3\\\"");
    assertThat(find(body(call("GET", "/api/games", p2, null)), id).get("my_request").get("status").asText()).isEqualTo("PENDING");
    JsonNode mine = body(call("GET", "/api/join-requests/mine", p2, null));
    assertThat(mine.get(0).get("game").get("title").asText()).isEqualTo("Volley 3");

    // Respond (FR-045): only the host; valid status; once
    call("PATCH", "/api/join-requests/" + r2.get("request_id").asLong(), p3, Map.of("status", "APPROVED")).andExpect(status().isNotFound());
    call("PATCH", "/api/join-requests/" + r2.get("request_id").asLong(), host, Map.of("status", "MAYBE")).andExpect(status().isBadRequest());
    JsonNode g = body(call("PATCH", "/api/join-requests/" + r2.get("request_id").asLong(), host, Map.of("status", "APPROVED")).andExpect(status().isOk()));
    assertThat(g.get("players_joined").asInt()).isEqualTo(2);
    assertThat(g.get("status").asText()).isEqualTo("OPEN");
    call("PATCH", "/api/join-requests/" + r2.get("request_id").asLong(), host, Map.of("status", "DECLINED")).andExpect(status().isConflict());
    assertThat(body(call("GET", "/api/notifications", p2, null)).toString()).contains("approved your request");

    // Last spot → FULL (FR-046); no more approvals or requests
    g = body(call("PATCH", "/api/join-requests/" + r3, host, Map.of("status", "APPROVED")));
    assertThat(g.get("players_joined").asInt()).isEqualTo(3);
    assertThat(g.get("status").asText()).isEqualTo("FULL");
    call("PATCH", "/api/join-requests/" + r4, host, Map.of("status", "APPROVED")).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("full")));
    call("GET", "/api/games?status=OPEN", p4, null).andExpect(status().isOk());
    assertThat(ids(body(call("GET", "/api/games?status=OPEN", p4, null)))).doesNotContain(id);
    assertThat(find(body(call("GET", "/api/games", p4, null)), id).get("status").asText()).isEqualTo("FULL");

    // Decline → the player is told and can't ask again
    g = body(call("PATCH", "/api/join-requests/" + r4, host, Map.of("status", "DECLINED")).andExpect(status().isOk()));
    assertThat(g.get("join_requests").findValuesAsText("status")).containsExactly("APPROVED", "APPROVED", "DECLINED");
    assertThat(body(call("GET", "/api/notifications", p4, null)).toString()).contains("declined your request");
    // Host's view lists every request with player names only
    JsonNode hosted = find(body(call("GET", "/api/games/mine", host, null)), id);
    assertThat(hosted.get("join_requests")).hasSize(3);
    assertThat(hosted.get("join_requests").get(0).get("player").has("email")).isFalse();
  }

  @Test void closeAndStartedGames() throws Exception {
    long id = body(call("POST", "/api/games", host, game("Closing soon", 6, inDays(3)))).get("game_id").asLong();
    long rq2 = body(call("POST", "/api/games/" + id + "/join-requests", p2, null)).get("request_id").asLong();
    call("POST", "/api/games/" + id + "/join-requests", p3, null);
    call("PATCH", "/api/join-requests/" + rq2, host, Map.of("status", "APPROVED"));
    call("POST", "/api/games/" + id + "/close", p2, null).andExpect(status().isNotFound());      // not the host
    JsonNode g = body(call("POST", "/api/games/" + id + "/close", host, null).andExpect(status().isOk()));
    assertThat(g.get("status").asText()).isEqualTo("CLOSED");
    assertThat(g.get("join_requests").findValuesAsText("status")).containsExactly("APPROVED", "DECLINED");   // pending → declined
    assertThat(body(call("GET", "/api/notifications", p3, null)).toString()).contains("closed \\\"Closing soon\\\"");
    assertThat(body(call("GET", "/api/notifications", p2, null)).toString()).contains("Check with them whether the game is still on");
    call("POST", "/api/games/" + id + "/close", host, null).andExpect(status().isConflict());
    call("POST", "/api/games/" + id + "/join-requests", p4, null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("closed")));
    assertThat(ids(body(call("GET", "/api/games", p4, null)))).doesNotContain(id);

    // A game that has started: hidden from browsing, no requests or answers
    long started = body(call("POST", "/api/games", host, game("Started", 6, inDays(1)))).get("game_id").asLong();
    long rs = body(call("POST", "/api/games/" + started + "/join-requests", p2, null)).get("request_id").asLong();
    OpenGame s = games.findById(started).orElseThrow(); s.setGameSchedule(Instant.now().minusSeconds(600)); games.save(s);
    assertThat(ids(body(call("GET", "/api/games", p3, null)))).doesNotContain(started);
    call("POST", "/api/games/" + started + "/join-requests", p3, null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("already started")));
    call("PATCH", "/api/join-requests/" + rs, host, Map.of("status", "APPROVED")).andExpect(status().isConflict());
    // The host still sees it (as started), upcoming games first
    JsonNode mine = body(call("GET", "/api/games/mine", host, null));
    assertThat(find(mine, started).get("started").asBoolean()).isTrue();
    call("POST", "/api/games/999999/join-requests", p2, null).andExpect(status().isNotFound());
  }

  // ---------- helpers ----------
  private List<Long> ids(JsonNode arr){ List<Long> out = new ArrayList<>(); arr.forEach(g -> out.add(g.get("game_id").asLong())); return out; }
  private JsonNode find(JsonNode arr, long id){ for (JsonNode g : arr) if (g.get("game_id").asLong() == id) return g; throw new AssertionError("game " + id + " not in " + arr); }
  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private ResultActions call(String method, String url, String token, Object body) throws Exception {
    var req = switch (method) { case "POST" -> post(url); case "PATCH" -> patch(url); default -> get(url); };
    req.header("Authorization", "Bearer " + token);
    if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    return mvc.perform(req);
  }
  private JsonNode body(ResultActions r) throws Exception { return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)); }
}
