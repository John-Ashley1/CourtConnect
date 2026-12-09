package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Hardening (branch hardening/validation-security): request validation, error shape, roles, ownership, CORS, JWT, DTOs. */
@SpringBootTest @AutoConfigureMockMvc
class ValidationSecurityTest {
  @MockBean Geocoder geocoder;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder; @Autowired JwtService jwt;

  String n, player, player2, fac, fac2, sys;

  @BeforeEach void setUp(){
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.33, 123.9));
    n = UUID.randomUUID().toString().substring(0, 6);
    player = jwt.generate(user("vp-" + n, Role.PLAYER));
    player2 = jwt.generate(user("vq-" + n, Role.PLAYER));
    fac = jwt.generate(user("vf-" + n, Role.FACILITY_ADMIN));
    fac2 = jwt.generate(user("vg-" + n, Role.FACILITY_ADMIN));
    sys = jwt.generate(user("vs-" + n, Role.SYSTEM_ADMIN));
  }

  /** Every error has the same keys, and none leaks a stack trace or exception class. */
  @Test void errorShapeIsTheSameEverywhere() throws Exception {
    List<ResultActions> errors = List.of(
      mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest()),   // 400 validation
      mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{not json")).andExpect(status().isBadRequest()),
      mvc.perform(get("/api/bookings/mine")).andExpect(status().isUnauthorized()),                                                      // 401
      call("GET", "/api/admin/users", player, null).andExpect(status().isForbidden()),                                                  // 403
      call("GET", "/api/bookings/999999999", player, null).andExpect(status().isNotFound()),                                            // 404
      call("GET", "/api/no-such-endpoint", player, null).andExpect(status().isNotFound()),
      call("GET", "/api/courts/abc", player, null).andExpect(status().isBadRequest()),
      call("DELETE", "/api/auth/me", player, null).andExpect(status().isMethodNotAllowed()));
    for (ResultActions r : errors) {
      JsonNode b = body(r);
      assertThat(b.has("timestamp") && b.has("status") && b.has("error") && b.has("message") && b.has("path") && b.has("fieldErrors"))
        .as(b.toString()).isTrue();
      String raw = b.toString();
      assertThat(raw).doesNotContain("Exception").doesNotContain("trace").doesNotContain("at com.courtconnect");
    }
    // 409: duplicate email
    Map<String,Object> reg = Map.of("fullName", "Dup Person", "email", "dup-" + n + "@test.local", "password", "Password1");
    mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(reg))).andExpect(status().isOk());
    mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(reg))).andExpect(status().isConflict());
  }

  @Test void requestBodiesAreValidated() throws Exception {
    String longText = "x".repeat(600);
    // Registration: name length (also after trimming), email length
    register(Map.of("fullName", longText, "email", "a" + n + "@test.local", "password", "Password1")).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.fullName").exists());
    register(Map.of("fullName", "  A  ", "email", "b" + n + "@test.local", "password", "Password1")).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.fullName").exists());
    register(Map.of("fullName", "Long Email", "email", "x".repeat(250) + "@t.co", "password", "Password1")).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.email").exists());
    // Sign-in: oversized input is refused without revealing anything
    mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", "a@b.co", "password", longText))))
      .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Incorrect email or password."));
    // Push tokens
    call("POST", "/api/push/tokens", player, Map.of("token", "")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.token").exists());
    call("POST", "/api/push/tokens", player, Map.of("token", longText)).andExpect(status().isBadRequest());
    call("POST", "/api/push/tokens/unregister", player, Map.of()).andExpect(status().isOk());   // signing out never fails
    // Admin user change
    long target = users.findByEmail("vq-" + n + "@test.local").orElseThrow().getId();
    call("PATCH", "/api/admin/users/" + target, sys, Map.of("role", longText)).andExpect(status().isBadRequest());
    // Booking hold: at most 4 slots
    call("POST", "/api/bookings", player, Map.of("courtId", 1, "slotIds", List.of(1, 2, 3, 4, 5))).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.slotIds").exists());
    // Court hours: payment limit range and time format (snake_case field names)
    long facility = body(call("POST", "/api/facilities", fac, Map.of("name", "Val Hub " + n, "phone", "09170000001", "address", "1 V St", "city", "Cebu City"))
      .andExpect(status().isCreated())).get("facility_id").asLong();
    long court = body(call("POST", "/api/facilities/" + facility + "/courts", fac, Map.of("court_name", "V1", "sport_type", "Basketball", "is_indoor", true, "rental_rate", 200))
      .andExpect(status().isCreated())).get("court_id").asLong();
    List<Map<String,Object>> week = new ArrayList<>();
    for (int d = 0; d < 7; d++) week.add(Map.of("day_of_week", d, "is_open", true, "open_time", d == 3 ? "7am" : "08:00:00", "close_time", "12:00:00"));
    call("PUT", "/api/courts/" + court + "/hours", fac, Map.of("slot_minutes", 60, "payment_hold_minutes", 99, "operating_hours", week)).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.payment_hold_minutes").exists());
    call("PUT", "/api/courts/" + court + "/hours", fac, Map.of("slot_minutes", 60, "payment_hold_minutes", 15, "operating_hours", week)).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.message").value("Use times like 06:00:00."));
    // Rate must be above 0
    call("PUT", "/api/courts/" + court, fac, Map.of("court_name", "V1", "sport_type", "Basketball", "is_indoor", true, "rental_rate", 0)).andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.rental_rate").exists());
    // Block reason is size-checked before the list check
    call("POST", "/api/slots/1/block", fac, Map.of("reason", longText)).andExpect(status().isBadRequest());
    // Games: oversized sport / skill
    call("POST", "/api/games", player, Map.of("title", "T", "sport_type", longText, "game_schedule", "2030-01-01T10:00:00Z", "duration_minutes", 60,
      "location", "Here", "max_players", 4)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sport_type").exists());
  }

  /** Changing an id never reaches someone else's data: other facility admin and other player get 404. */
  @Test void ownershipAcrossUsers() throws Exception {
    long facility = body(call("POST", "/api/facilities", fac, Map.of("name", "Own Hub " + n, "phone", "09170000002", "address", "2 O St", "city", "Cebu City"))
      .andExpect(status().isCreated())).get("facility_id").asLong();
    Map<String,Object> courtBody = Map.of("court_name", "O1", "sport_type", "Badminton", "is_indoor", true, "rental_rate", 150);
    long court = body(call("POST", "/api/facilities/" + facility + "/courts", fac, courtBody).andExpect(status().isCreated())).get("court_id").asLong();

    // Another facility administrator: can't edit the facility, add/edit courts, see its schedule or report
    call("PUT", "/api/facilities/" + facility, fac2, Map.of("name", "Taken", "phone", "09170000003", "address", "x", "city", "Cebu City")).andExpect(status().isNotFound());
    call("POST", "/api/facilities/" + facility + "/courts", fac2, courtBody).andExpect(status().isNotFound());
    call("PUT", "/api/courts/" + court, fac2, courtBody).andExpect(status().isNotFound());
    call("DELETE", "/api/courts/" + court, fac2, null).andExpect(status().isNotFound());
    call("GET", "/api/facilities/" + facility + "/schedule?date=2030-01-01", fac2, null).andExpect(status().isNotFound());
    call("GET", "/api/reports/facility?facilityId=" + facility, fac2, null).andExpect(status().isNotFound());

    // A player's booking: hidden from other players and other facilities
    String day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Manila")).plusDays(2).toString();
    JsonNode slots = body(call("GET", "/api/courts/" + court + "/slots?date=" + day, player, null).andExpect(status().isOk()));
    long slot = -1; for (JsonNode s : slots) if (s.get("status").asText().equals("AVAILABLE")) { slot = s.get("slot_id").asLong(); break; }
    assertThat(slot).isPositive();
    long booking = body(call("POST", "/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(slot))).andExpect(status().isCreated()))
      .get("booking_id").asLong();
    call("GET", "/api/bookings/" + booking, player2, null).andExpect(status().isNotFound());
    call("POST", "/api/bookings/" + booking + "/cancel", player2, null).andExpect(status().isNotFound());
    call("GET", "/api/bookings/" + booking + "/history", player2, null).andExpect(status().isNotFound());
    call("POST", "/api/payments/" + booking + "/verify", player2, null).andExpect(status().isNotFound());
    call("POST", "/api/payments/checkout", player2, Map.of("bookingId", booking)).andExpect(status().isNotFound());
    call("POST", "/api/facility-bookings/" + booking + "/confirm", fac2, null).andExpect(status().isNotFound());
    call("POST", "/api/facility-bookings/" + booking + "/cancel", fac2, null).andExpect(status().isNotFound());
    // ...and the owner still can
    call("GET", "/api/bookings/" + booking, player, null).andExpect(status().isOk());

    // Roles are checked on the server, not only in the menus
    call("POST", "/api/facilities", player, Map.of("name", "P", "phone", "09170000004", "address", "x", "city", "Cebu City")).andExpect(status().isForbidden());
    call("POST", "/api/bookings", fac, Map.of("courtId", court, "slotIds", List.of(slot))).andExpect(status().isForbidden());
    call("GET", "/api/facility-bookings", player, null).andExpect(status().isForbidden());
    call("GET", "/api/admin/summary", fac, null).andExpect(status().isForbidden());
  }

  /** Responses are DTOs: no password hashes, token versions or entity internals. */
  @Test void responsesExposeNoInternals() throws Exception {
    for (String url : List.of("/api/auth/me", "/api/users/me", "/api/admin/users")) {
      String raw = call("GET", url, url.contains("admin") ? sys : player, null).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8).toLowerCase();
      assertThat(raw).doesNotContain("password").doesNotContain("token_version").doesNotContain("tokenversion").doesNotContain("$2a$");
    }
  }

  /** CORS: only the configured frontend origin; any other website is refused. */
  @Test void corsAllowsOnlyTheFrontend() throws Exception {
    mvc.perform(options("/api/auth/login").header("Origin", "http://localhost:5173").header("Access-Control-Request-Method", "POST"))
      .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    mvc.perform(options("/api/auth/login").header("Origin", "https://evil.example").header("Access-Control-Request-Method", "POST"))
      .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  /** No usable default JWT secret: a missing or short one gives a random key, so tokens from one run don't work in another. */
  @Test void weakJwtSecretIsNeverUsed(){
    var a = JwtService.keyFor(""); var b = JwtService.keyFor("short");
    assertThat(a.getEncoded()).isNotEqualTo(b.getEncoded());
    assertThat(JwtService.keyFor("").getEncoded()).isNotEqualTo(a.getEncoded());
    String secret = "s".repeat(40);
    assertThat(JwtService.keyFor(secret).getEncoded()).isEqualTo(JwtService.keyFor(secret).getEncoded());
  }

  private ResultActions register(Map<String,Object> body) throws Exception {
    return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
  }
  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private ResultActions call(String method, String url, String token, Object body) throws Exception {
    var req = switch (method) { case "POST" -> post(url); case "PATCH" -> patch(url); case "PUT" -> put(url); case "DELETE" -> delete(url); default -> get(url); };
    req.header("Authorization", "Bearer " + token);
    if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    return mvc.perform(req);
  }
  private JsonNode body(ResultActions r) throws Exception { return TestPages.items(json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))); }
}
