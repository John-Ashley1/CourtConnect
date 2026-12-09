package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Module 5: push tokens (FR-055), delivery through Firebase (FR-056, mocked here) for every notification (FR-048, FR-049,
 * FR-051), reminders (FR-050) and schedule-change notices (FR-049).
 */
@SpringBootTest @AutoConfigureMockMvc
class NotificationPushTest {
  static final ZoneId MANILA = ZoneId.of("Asia/Manila");
  @MockBean Geocoder geocoder;
  @MockBean PushSender sender;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder; @Autowired JwtService jwt;
  @Autowired PushTokenRepository tokens; @Autowired BookingRepository bookings; @Autowired BookingReminder reminder;
  @Autowired NotificationService notifications; @Autowired TransactionTemplate tx;

  User hostUser, playerUser; String host, player, admin; String n;

  @BeforeEach void setUp(){
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.33, 123.9));
    when(sender.enabled()).thenReturn(true);
    when(sender.send(anyList(), anyMap())).thenReturn(List.of());
    n = UUID.randomUUID().toString().substring(0, 6);
    hostUser = user("nh-" + n, Role.PLAYER); playerUser = user("np-" + n, Role.PLAYER);
    host = jwt.generate(hostUser); player = jwt.generate(playerUser); admin = jwt.generate(user("na-" + n, Role.FACILITY_ADMIN));
  }
  String tok(String who){ return "fcm-token-" + who + "-" + n + "-0123456789abcdef"; }

  @Test void registerAndUnregisterDevices() throws Exception {
    call("POST", "/api/push/tokens", player, Map.of("token", tok("a"), "device", "Edge on Windows")).andExpect(status().isOk());
    call("POST", "/api/push/tokens", player, Map.of("token", tok("a"))).andExpect(status().isOk());          // same device again: still one
    JsonNode st = body(call("GET", "/api/push/status", player, null));
    assertThat(st.get("server_enabled").asBoolean()).isTrue();
    assertThat(st.get("devices").asInt()).isEqualTo(1);
    call("POST", "/api/push/tokens", player, Map.of("token", "short")).andExpect(status().isBadRequest());
    // Someone else can't remove my token; a browser used by another user moves to them
    call("POST", "/api/push/tokens/unregister", host, Map.of("token", tok("a"))).andExpect(status().isOk());
    assertThat(body(call("GET", "/api/push/status", player, null)).get("devices").asInt()).isEqualTo(1);
    call("POST", "/api/push/tokens", host, Map.of("token", tok("a"))).andExpect(status().isOk());
    assertThat(body(call("GET", "/api/push/status", player, null)).get("devices").asInt()).isZero();
    assertThat(body(call("GET", "/api/push/status", host, null)).get("devices").asInt()).isEqualTo(1);
    call("POST", "/api/push/tokens/unregister", host, Map.of("token", tok("a"))).andExpect(status().isOk());
    assertThat(body(call("GET", "/api/push/status", host, null)).get("devices").asInt()).isZero();
    // At most 10 devices per user: the oldest is dropped
    for (int i = 0; i < 12; i++) call("POST", "/api/push/tokens", player, Map.of("token", tok("d" + i)));
    assertThat(body(call("GET", "/api/push/status", player, null)).get("devices").asInt()).isEqualTo(10);
    mvc.perform(get("/api/push/status")).andExpect(status().isUnauthorized());
  }

  @Test void everyNotificationIsPushedAfterCommit() throws Exception {
    call("POST", "/api/push/tokens", host, Map.of("token", tok("host")));
    // FR-051: a join request notifies the host → push with title, body and a link into the app
    long game = body(call("POST", "/api/games", host, Map.of("title", "Push game", "sport_type", "Tennis", "game_schedule", Instant.now().plus(Duration.ofDays(2)).toString(),
      "duration_minutes", 60, "location", "Banilad", "max_players", 4))).get("game_id").asLong();
    call("POST", "/api/games/" + game + "/join-requests", player, null).andExpect(status().isCreated());
    @SuppressWarnings("unchecked") ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
    verify(sender, timeout(3000)).send(eq(List.of(tok("host"))), data.capture());
    assertThat(data.getValue().get("title")).isEqualTo("Find Players");
    assertThat(data.getValue().get("body")).contains("wants to join your game \"Push game\"");
    assertThat(data.getValue().get("link")).isEqualTo("/player/my-games");
    assertThat(data.getValue().get("tag")).isEqualTo("game");

    // A change that is rolled back sends nothing (the in-app notification isn't saved either)
    clearInvocations(sender);
    try { tx.executeWithoutResult(s -> { notifications.send(hostUser, Notification.Type.BOOKING, "never sent"); throw new IllegalStateException("rollback"); }); }
    catch (IllegalStateException expected) {}
    Thread.sleep(500);
    verify(sender, never()).send(anyList(), anyMap());
    assertThat(body(call("GET", "/api/notifications", host, null)).toString()).doesNotContain("never sent");

    // Tokens Firebase rejects are forgotten
    when(sender.send(anyList(), anyMap())).thenReturn(List.of(tok("host")));
    tx.executeWithoutResult(s -> notifications.send(hostUser, Notification.Type.GAME, "dead token test"));
    verify(sender, timeout(3000)).send(eq(List.of(tok("host"))), anyMap());
    for (int i = 0; i < 30 && tokens.findByToken(tok("host")).isPresent(); i++) Thread.sleep(100);
    assertThat(tokens.findByToken(tok("host"))).isEmpty();

    // Push off (no credentials): nothing sent, in-app still works
    clearInvocations(sender);
    when(sender.enabled()).thenReturn(false);
    call("POST", "/api/push/tokens", host, Map.of("token", tok("host2")));
    assertThat(body(call("GET", "/api/push/status", host, null)).get("server_enabled").asBoolean()).isFalse();
    tx.executeWithoutResult(s -> notifications.send(hostUser, Notification.Type.GAME, "in-app only"));
    Thread.sleep(500);
    verify(sender, never()).send(anyList(), anyMap());
    assertThat(body(call("GET", "/api/notifications", host, null)).toString()).contains("in-app only");
  }

  @Test void passwordChangeForgetsDevices() throws Exception {
    call("POST", "/api/push/tokens", player, Map.of("token", tok("p1")));
    call("POST", "/api/push/tokens", player, Map.of("token", tok("p2")));
    call("POST", "/api/users/me/password", player, Map.of("currentPassword", "Password1", "newPassword", "Password2")).andExpect(status().isOk());
    assertThat(tokens.findByToken(tok("p1"))).isEmpty();
    assertThat(tokens.findByToken(tok("p2"))).isEmpty();
  }

  @Test void remindersAndScheduleChanges() throws Exception {
    long fac = body(call("POST", "/api/facilities", admin, Map.of("name", "Push Hub " + n, "phone", "09170000001", "address", "1 Push St", "city", "Cebu City"))).get("facility_id").asLong();
    long court = body(call("POST", "/api/facilities/" + fac + "/courts", admin, Map.of("court_name", "Court P", "sport_type", "Tennis", "rental_rate", 200))).get("court_id").asLong();
    LocalDate day = LocalDate.now(MANILA).plusDays(2);
    JsonNode slots = body(call("GET", "/api/courts/" + court + "/slots?date=" + day, player, null));
    Booking soon = confirmed(court, slots.get(0), 60), later = confirmed(court, slots.get(1), 5 * 60), past = confirmed(court, slots.get(2), -30);

    // FR-050: within 2 hours → reminded once; 5 hours away or already started → not
    int sent = reminder.run();
    assertThat(sent).isGreaterThanOrEqualTo(1);
    // Only reminder messages count (the confirmation notifications also mention each booking's code)
    String reminders = String.join("\n", body(call("GET", "/api/notifications", player, null)).findValuesAsText("message").stream()
      .filter(m -> m.startsWith("Reminder:")).toList());
    assertThat(reminders).contains("Reminder: Court P at Push Hub " + n).contains(soon.getQrCode());
    assertThat(reminders).doesNotContain(later.getQrCode()).doesNotContain(past.getQrCode());
    assertThat(bookings.findById(soon.getId()).orElseThrow().getReminderSentAt()).isNotNull();
    reminder.run();
    assertThat(body(call("GET", "/api/notifications", player, null)).findValuesAsText("message").stream().filter(m -> m.contains(soon.getQrCode()) && m.startsWith("Reminder")).count()).isEqualTo(1);

    // FR-049: new hours that no longer cover a booking → the player and the facility are told; the booking stays valid
    JsonNode slotsFar = body(call("GET", "/api/courts/" + court + "/slots?date=" + day.plusDays(1), player, null));
    JsonNode evening = null;
    for (JsonNode s : slotsFar) if (s.get("start_time").asText().startsWith("20:")) evening = s;
    long bookingId = body(call("POST", "/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(evening.get("slot_id").asLong())))).get("booking_id").asLong();
    call("POST", "/api/facility-bookings/" + bookingId + "/confirm", admin, null).andExpect(status().isOk());
    List<Map<String, Object>> week = new ArrayList<>();
    for (int d = 0; d < 7; d++) week.add(Map.of("day_of_week", d, "is_open", true, "open_time", "06:00:00", "close_time", "18:00:00"));
    call("PUT", "/api/courts/" + court + "/hours", admin, Map.of("slot_minutes", 60, "payment_hold_minutes", 15, "operating_hours", week)).andExpect(status().isOk());
    String code = bookings.findById(bookingId).orElseThrow().getQrCode();
    assertThat(body(call("GET", "/api/notifications", player, null)).toString()).contains("changed the opening hours of Court P").contains(code + " (");
    assertThat(body(call("GET", "/api/notifications", admin, null)).toString()).contains("outside the new hours of Court P: ").contains(code);
    assertThat(body(call("GET", "/api/bookings/" + bookingId, player, null)).get("status").asText()).isEqualTo("CONFIRMED");
  }

  /** A confirmed booking for this slot, moved to start {@code startInMinutes} from now (today). */
  private Booking confirmed(long court, JsonNode slot, int startInMinutes) throws Exception {
    long id = body(call("POST", "/api/bookings", player, Map.of("courtId", court, "slotIds", List.of(slot.get("slot_id").asLong())))).get("booking_id").asLong();
    call("POST", "/api/facility-bookings/" + id + "/confirm", admin, null).andExpect(status().isOk());
    Booking b = bookings.findById(id).orElseThrow();
    LocalDateTime start = LocalDateTime.now(MANILA).withSecond(0).withNano(0).plusMinutes(startInMinutes);
    b.setSlotDate(start.toLocalDate()); b.setStartTime(start.toLocalTime()); b.setEndTime(start.toLocalTime().plusMinutes(59));
    return bookings.save(b);
  }

  // ---------- helpers ----------
  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private ResultActions call(String method, String url, String token, Object body) throws Exception {
    var req = switch (method) { case "POST" -> post(url); case "PUT" -> put(url); default -> get(url); };
    req.header("Authorization", "Bearer " + token);
    if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    return mvc.perform(req);
  }
  private JsonNode body(ResultActions r) throws Exception { return TestPages.items(json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))); }
}
