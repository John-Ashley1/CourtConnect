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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** FR-006 (users and roles), FR-059 (booking history), FR-061 – FR-066 (reports, access, monitoring, summaries). */
@SpringBootTest @AutoConfigureMockMvc
class AdminReportTest {
  static final ZoneId MANILA = ZoneId.of("Asia/Manila");
  @MockBean Geocoder geocoder;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder; @Autowired JwtService jwt;
  @Autowired BookingRepository bookings; @Autowired PaymentRepository payments;

  String n, sys, fac, fac2, player, player2; User playerUser, facUser;

  @BeforeEach void setUp(){
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.33, 123.9));
    n = UUID.randomUUID().toString().substring(0, 6);
    sys = jwt.generate(user("rs-" + n, Role.SYSTEM_ADMIN));
    facUser = user("rf-" + n, Role.FACILITY_ADMIN); fac = jwt.generate(facUser);
    fac2 = jwt.generate(user("rg-" + n, Role.FACILITY_ADMIN));
    playerUser = user("rp-" + n, Role.PLAYER); player = jwt.generate(playerUser);
    player2 = jwt.generate(user("rq-" + n, Role.PLAYER));
  }

  @Test void usersRolesAndActivation() throws Exception {
    JsonNode list = body(call("GET", "/api/admin/users", sys, null).andExpect(status().isOk()));
    JsonNode me = find(list, "user_id", users.findByEmail("rs-" + n + "@test.local").orElseThrow().getId());
    assertThat(me.get("is_me").asBoolean()).isTrue();
    assertThat(find(list, "user_id", facUser.getId()).get("status").asText()).isEqualTo("ACTIVE");
    call("GET", "/api/admin/users", fac, null).andExpect(status().isForbidden());
    call("GET", "/api/admin/users", player, null).andExpect(status().isForbidden());

    // Never on your own account
    call("PATCH", "/api/admin/users/" + me.get("user_id").asLong(), sys, Map.of("role", "PLAYER")).andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value("You can't change your own role."));
    call("PATCH", "/api/admin/users/" + me.get("user_id").asLong(), sys, Map.of("status", "DEACTIVATED")).andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value("You can't deactivate your own account."));
    call("PATCH", "/api/admin/users/" + playerUser.getId(), sys, Map.of("role", "KING")).andExpect(status().isBadRequest());
    call("PATCH", "/api/admin/users/999999", sys, Map.of("role", "PLAYER")).andExpect(status().isNotFound());

    // Role change: applies at once (old sign-in ends), the person is told
    JsonNode changed = body(call("PATCH", "/api/admin/users/" + playerUser.getId(), sys, Map.of("role", "FACILITY_ADMIN")).andExpect(status().isOk()));
    assertThat(changed.get("role").asText()).isEqualTo("FACILITY_ADMIN");
    call("GET", "/api/auth/me", player, null).andExpect(status().isUnauthorized());
    String again = login("rp-" + n + "@test.local");
    assertThat(body(call("GET", "/api/auth/me", again, null)).get("role").asText()).isEqualTo("FACILITY_ADMIN");
    assertThat(body(call("GET", "/api/notifications", again, null)).toString()).contains("now a Facility Administrator");

    // Deactivate: can't sign in, old sign-in rejected; activate again → can sign in
    call("PATCH", "/api/admin/users/" + playerUser.getId(), sys, Map.of("status", "DEACTIVATED")).andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("DEACTIVATED"));
    call("GET", "/api/auth/me", again, null).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", "rp-" + n + "@test.local", "password", "Password1"))))
      .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value(containsString("deactivated")));
    // A wrong password still says only "incorrect" (doesn't reveal the account state)
    mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", "rp-" + n + "@test.local", "password", "Wrong123"))))
      .andExpect(status().isUnauthorized());
    call("PATCH", "/api/admin/users/" + playerUser.getId(), sys, Map.of("status", "ACTIVE")).andExpect(status().isOk());
    assertThat(login("rp-" + n + "@test.local")).isNotBlank();

    // A facility administrator who manages a facility keeps the role (the facility would have no manager)
    call("POST", "/api/facilities", fac, Map.of("name", "Kept Hub " + n, "phone", "09170000009", "address", "9 K St", "city", "Cebu City"))
      .andExpect(status().isCreated());
    call("PATCH", "/api/admin/users/" + facUser.getId(), sys, Map.of("role", "PLAYER")).andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value(containsString("manages 1 facility")));
    assertThat(users.findById(facUser.getId()).orElseThrow().getRole()).isEqualTo(Role.FACILITY_ADMIN);
    call("GET", "/api/auth/me", fac, null).andExpect(status().isOk());   // not signed out by the refused change
    // ...but can still be deactivated
    call("PATCH", "/api/admin/users/" + facUser.getId(), sys, Map.of("status", "DEACTIVATED")).andExpect(status().isOk());
  }

  @Test void facilityReportSummaryAndMonitoring() throws Exception {
    long hubA = id(call("POST", "/api/facilities", fac, Map.of("name", "Report Hub A " + n, "phone", "09170000001", "address", "1 A St", "city", "Cebu City")), "facility_id");
    long hubB = id(call("POST", "/api/facilities", fac, Map.of("name", "Report Hub B " + n, "phone", "09170000002", "address", "2 B St", "city", "Cebu City")), "facility_id");
    long other = id(call("POST", "/api/facilities", fac2, Map.of("name", "Other Hub " + n, "phone", "09170000003", "address", "3 C St", "city", "Cebu City")), "facility_id");
    long c1 = id(call("POST", "/api/facilities/" + hubA + "/courts", fac, Map.of("court_name", "A1", "sport_type", "Tennis", "rental_rate", 200)), "court_id");
    long c2 = id(call("POST", "/api/facilities/" + hubB + "/courts", fac, Map.of("court_name", "B1", "sport_type", "Badminton", "rental_rate", 150)), "court_id");
    long c3 = id(call("POST", "/api/facilities/" + other + "/courts", fac2, Map.of("court_name", "O1", "sport_type", "Tennis", "rental_rate", 300)), "court_id");

    LocalDate today = LocalDate.now(MANILA);
    // In the last 7 days: A1 – confirmed+paid at 18:00, confirmed by facility at 18:00, cancelled, expired; B1 – confirmed 07:00, pending
    Booking paid = make(c1, 0, today.minusDays(1), 18, Booking.Status.CONFIRMED);
    make(c1, 1, today.minusDays(2), 18, Booking.Status.CONFIRMED);
    make(c1, 2, today.minusDays(3), 9, Booking.Status.CANCELLED);
    make(c1, 3, today.minusDays(4), 10, Booking.Status.EXPIRED);
    make(c2, 0, today.minusDays(1), 7, Booking.Status.CONFIRMED);
    make(c2, 1, today, 23, Booking.Status.PENDING);
    make(c1, 4, today.minusDays(20), 18, Booking.Status.CONFIRMED);   // only in the 30-day report
    make(c3, 0, today.minusDays(1), 18, Booking.Status.CONFIRMED);    // another administrator's facility
    Payment p = new Payment(paid, "GCash", new BigDecimal("200.00")); p.markPaid("pay_x", Instant.now()); payments.save(p);

    JsonNode r = body(call("GET", "/api/reports/facility?days=7", fac, null).andExpect(status().isOk()));
    assertThat(r.get("total").asInt()).isEqualTo(6);
    assertThat(r.get("confirmed").asInt()).isEqualTo(3);
    assertThat(r.get("cancelled").asInt()).isEqualTo(1);
    assertThat(r.get("expired").asInt()).isEqualTo(1);
    assertThat(r.get("pending").asInt()).isEqualTo(1);
    assertThat(r.get("paid_value").decimalValue()).isEqualByComparingTo("200");
    assertThat(hour(r, 18)).isEqualTo(2);           // FR-062: busiest start hour
    assertThat(hour(r, 7)).isEqualTo(1);
    assertThat(r.get("peak").get(0).get("hour").asInt()).isEqualTo(6);
    assertThat(r.get("by_court").get(0).get("court_name").asText()).isEqualTo("A1");
    assertThat(r.get("by_court").get(0).get("count").asInt()).isEqualTo(2);
    assertThat(r.get("utilization").asDouble()).isBetween(0.0, 1.0);
    // Courts made today only have slots from now on, so the window may have none yet; booked can never exceed bookable
    assertThat(r.get("booked_slots").asInt()).isLessThanOrEqualTo(r.get("bookable_slots").asInt());
    assertThat(body(call("GET", "/api/reports/facility?days=30", fac, null)).get("confirmed").asInt()).isEqualTo(4);
    assertThat(body(call("GET", "/api/reports/facility?days=7&facilityId=" + hubB, fac, null)).get("total").asInt()).isEqualTo(2);
    // FR-064: only your own facilities, only facility administrators, valid periods
    call("GET", "/api/reports/facility?days=7&facilityId=" + other, fac, null).andExpect(status().isNotFound());
    call("GET", "/api/reports/facility", player, null).andExpect(status().isForbidden());
    call("GET", "/api/reports/facility", sys, null).andExpect(status().isForbidden());
    call("GET", "/api/reports/facility?days=5", fac, null).andExpect(status().isBadRequest());

    // FR-066: system-wide summary
    JsonNode s = body(call("GET", "/api/admin/summary?days=7", sys, null).andExpect(status().isOk()));
    assertThat(s.get("users").get("total").asInt()).isGreaterThanOrEqualTo(6);
    assertThat(s.get("users").get("SYSTEM_ADMIN").asInt()).isGreaterThanOrEqualTo(1);
    assertThat(s.get("bookings").get("CONFIRMED").asInt()).isGreaterThanOrEqualTo(4);
    assertThat(s.get("facilities").asInt()).isGreaterThanOrEqualTo(3);
    assertThat(s.get("top_facilities").findValuesAsText("name")).contains("Report Hub A " + n);
    assertThat(s.get("services").get("maps").asBoolean()).isTrue();
    assertThat(s.get("services").get("payments").asBoolean()).isFalse();   // no keys in tests
    call("GET", "/api/admin/summary", fac, null).andExpect(status().isForbidden());

    // FR-065: every facility with administrator, courts and 30-day activity
    JsonNode all = body(call("GET", "/api/admin/facilities", sys, null).andExpect(status().isOk()));
    JsonNode a = find(all, "facility_id", hubA);
    assertThat(a.get("admin").get("email").asText()).isEqualTo("rf-" + n + "@test.local");
    assertThat(a.get("courts").get(0).get("court_name").asText()).isEqualTo("A1");
    assertThat(a.get("bookings_30d").asInt()).isEqualTo(3);
    assertThat(a.get("created_at").asText()).isNotBlank();
    call("GET", "/api/admin/facilities", fac, null).andExpect(status().isForbidden());
  }

  @Test void bookingHistory() throws Exception {
    long hub = id(call("POST", "/api/facilities", fac, Map.of("name", "History Hub " + n, "phone", "09170000001", "address", "1 H St", "city", "Cebu City")), "facility_id");
    long court = id(call("POST", "/api/facilities/" + hub + "/courts", fac, Map.of("court_name", "H1", "sport_type", "Tennis", "rental_rate", 200)), "court_id");
    JsonNode slots = body(call("GET", "/api/courts/" + court + "/slots?date=" + LocalDate.now(MANILA).plusDays(3), player, null));
    long b = id(call("POST", "/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(slots.get(0).get("slot_id").asLong()))), "booking_id");
    call("POST", "/api/facility-bookings/" + b + "/confirm", fac, null).andExpect(status().isOk());
    call("POST", "/api/bookings/" + b + "/cancel", player, null).andExpect(status().isOk());

    JsonNode h = body(call("GET", "/api/facility-bookings/" + b + "/history", fac, null).andExpect(status().isOk()));
    assertThat(h.findValuesAsText("to_status")).containsExactly("PENDING", "CONFIRMED", "CANCELLED");
    assertThat(h.get(0).get("from_status").isNull()).isTrue();
    assertThat(h.get(1).get("actor_role").asText()).isEqualTo("FACILITY_ADMIN");
    assertThat(h.get(1).get("actor_name").asText()).isEqualTo("User rf-" + n);
    assertThat(h.get(2).get("note").asText()).isEqualTo("Cancelled by the player");
    JsonNode mine = body(call("GET", "/api/bookings/" + b + "/history", player, null).andExpect(status().isOk()));
    assertThat(mine).hasSize(3);
    assertThat(mine.get(1).get("actor_name").isNull()).isTrue();        // players don't see staff names
    call("GET", "/api/bookings/" + b + "/history", player2, null).andExpect(status().isNotFound());
    call("GET", "/api/facility-bookings/" + b + "/history", fac2, null).andExpect(status().isNotFound());
  }

  // ---------- helpers ----------
  /** A booking on this court (slot index i of the court's slots 3 days ahead), moved to the given day/hour with the given status. */
  private Booking make(long court, int i, LocalDate day, int hour, Booking.Status status) throws Exception {
    JsonNode slots = body(call("GET", "/api/courts/" + court + "/slots?date=" + LocalDate.now(MANILA).plusDays(3), player, null));
    long id = id(call("POST", "/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(slots.get(i).get("slot_id").asLong()))), "booking_id");
    Booking b = bookings.findById(id).orElseThrow();
    b.setSlotDate(day); b.setStartTime(LocalTime.of(hour, 0)); b.setEndTime(LocalTime.of(hour, 59)); b.setStatus(status);
    return bookings.save(b);
  }
  private int hour(JsonNode r, int h){ for (JsonNode x : r.get("peak")) if (x.get("hour").asInt() == h) return x.get("count").asInt(); return -1; }
  private JsonNode find(JsonNode arr, String key, long id){ for (JsonNode x : arr) if (x.get(key).asLong() == id) return x; throw new AssertionError(key + "=" + id + " not found"); }
  private long id(ResultActions r, String key) throws Exception { return body(r).get(key).asLong(); }
  private String login(String email) throws Exception {
    return body(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "password", "Password1"))))
      .andExpect(status().isOk())).get("token").asText();
  }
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
  private JsonNode body(ResultActions r) throws Exception { return TestPages.items(json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))); }
}
