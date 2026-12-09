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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * FR-028 QR check-in: only the booking's facility, only Confirmed bookings, on the day from 60 minutes before the
 * start until the end, once. FR-027: the player sees the check-in on their booking.
 * Booking times are set relative to "now" in the database, so every rule is tested at any time of day.
 */
@SpringBootTest @AutoConfigureMockMvc
class CheckInTest {
  static final ZoneId MANILA = ZoneId.of("Asia/Manila");
  @MockBean Geocoder geocoder;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder;
  @Autowired JwtService jwt; @Autowired BookingRepository bookings;

  String admin, otherAdmin, player, adminName; long court; JsonNode slots;

  @BeforeEach void setUp() throws Exception {
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.3157, 123.8854));
    String n = UUID.randomUUID().toString().substring(0, 6);
    User a = user("ca-" + n, Role.FACILITY_ADMIN); adminName = a.getFullName();
    admin = jwt.generate(a); otherAdmin = jwt.generate(user("co-" + n, Role.FACILITY_ADMIN)); player = jwt.generate(user("cp-" + n, Role.PLAYER));
    long fac = postJson("/api/facilities", admin, Map.of("name", "Check Hub " + n, "phone", "09170000001", "address", "1 Check St", "city", "Cebu City")).get("facility_id").asLong();
    court = postJson("/api/facilities/" + fac + "/courts", admin, Map.of("court_name", "Court C", "sport_type", "Tennis", "rental_rate", 200)).get("court_id").asLong();
    slots = getJson("/api/courts/" + court + "/slots?date=" + LocalDate.now(MANILA).plusDays(2), player);
  }

  /** A booking at this facility with the given status, set to start {@code startMin} minutes from now and last {@code lengthMin}. */
  private Booking booking(int slot, Booking.Status status, int startMin, int lengthMin){
    long id = postJson("/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(slots.get(slot).get("slot_id").asLong()))).get("booking_id").asLong();
    Booking b = bookings.findById(id).orElseThrow();
    LocalDateTime start = LocalDateTime.now(MANILA).withSecond(0).withNano(0).plusMinutes(startMin), end = start.plusMinutes(lengthMin);
    // Bookings never cross midnight in the app: end at 23:59 at the latest
    if (!end.toLocalDate().equals(start.toLocalDate())) end = start.toLocalDate().atTime(23, 59);
    b.setSlotDate(start.toLocalDate()); b.setStartTime(start.toLocalTime()); b.setEndTime(end.toLocalTime()); b.setStatus(status);
    return bookings.save(b);
  }

  @Test void verifiesCodesOnlyAtOwnFacility() throws Exception {
    Booking b = booking(0, Booking.Status.CONFIRMED, 10, 60);
    // Scanned/typed codes are trimmed and upper-cased
    verify(admin, " " + b.getQrCode().toLowerCase() + " ").andExpect(status().isOk())
      .andExpect(jsonPath("$.booking_id").value(b.getId())).andExpect(jsonPath("$.player.full_name").exists())
      .andExpect(jsonPath("$.checked_in_at").doesNotExist());
    verify(admin, "HELLO").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.code").value(containsString("CC-2611-AB3CD4")));
    verify(admin, "CC-2611-ZZZZZZ").andExpect(status().isNotFound());
    verify(otherAdmin, b.getQrCode()).andExpect(status().isNotFound());   // another facility: looks like it doesn't exist
    verify(player, b.getQrCode()).andExpect(status().isForbidden());
  }

  @Test void checksInOnceInsideTheWindow() throws Exception {
    // Needs a booking that starts and ends today
    org.junit.jupiter.api.Assumptions.assumeTrue(LocalDateTime.now(MANILA).getHour() < 23, "runs before 23:00");
    Booking b = booking(1, Booking.Status.CONFIRMED, 30, 60);   // starts in 30 min: window is open
    checkIn(otherAdmin, b.getId()).andExpect(status().isNotFound());
    checkIn(player, b.getId()).andExpect(status().isForbidden());
    checkIn(admin, b.getId()).andExpect(status().isOk())
      .andExpect(jsonPath("$.checked_in_at").isNotEmpty()).andExpect(jsonPath("$.checked_in_by").value(adminName));
    checkIn(admin, b.getId()).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("already checked in")))
      .andExpect(jsonPath("$.message").value(containsString(adminName)));
    // FR-027: the player and the facility's records show it
    assertThat(getJson("/api/bookings/" + b.getId(), player).get("checked_in_by").asText()).isEqualTo(adminName);
    assertThat(getJson("/api/facility-bookings?period=all", admin).findValuesAsText("checked_in_by")).contains(adminName);
  }

  @Test void refusesWrongStatusDayOrTime() throws Exception {
    LocalDateTime now = LocalDateTime.now(MANILA);
    checkIn(admin, booking(2, Booking.Status.PENDING, 10, 60).getId()).andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value(containsString("not paid or confirmed yet")));
    Booking cancelled = booking(3, Booking.Status.CONFIRMED, 10, 60);
    cancelled.cancel("PLAYER", java.time.Instant.now()); bookings.save(cancelled);
    checkIn(admin, cancelled.getId()).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("cancelled")));
    checkIn(admin, booking(4, Booking.Status.CONFIRMED, 24 * 60 + 30, 60).getId()).andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value(containsString("not today")));
    // The time-of-day rules need room before midnight (tests near midnight would land on another day)
    if (now.getHour() >= 1 && now.getHour() <= 20) {
      checkIn(admin, booking(5, Booking.Status.CONFIRMED, 120, 60).getId()).andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(containsString("opens at")));
      checkIn(admin, booking(6, Booking.Status.CONFIRMED, -61, 60).getId()).andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(containsString("can't be checked in any more")));
    }
  }

  // ---------- helpers ----------

  private ResultActions verify(String token, String code) throws Exception {
    return mvc.perform(get("/api/check-in/{code}", code).header("Authorization", "Bearer " + token));
  }
  private ResultActions checkIn(String token, long id) throws Exception {
    return mvc.perform(post("/api/check-in/" + id).header("Authorization", "Bearer " + token));
  }
  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private JsonNode postJson(String url, String token, Object body){
    try {
      return json.readTree(mvc.perform(post(url).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(body))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    } catch (Exception e) { throw new IllegalStateException(e); }
  }
  private JsonNode getJson(String url, String token) throws Exception {
    return TestPages.items(json.readTree(mvc.perform(get(url).header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)));
  }
}
