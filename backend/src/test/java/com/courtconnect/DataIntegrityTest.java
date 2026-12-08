package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Hardening (branch hardening/data-integrity): pagination of growing lists, database constraints, delete rules. */
@SpringBootTest @AutoConfigureMockMvc
class DataIntegrityTest {
  static final ZoneId MANILA = ZoneId.of("Asia/Manila");
  @MockBean Geocoder geocoder;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder; @Autowired JwtService jwt;
  @Autowired CourtRepository courts; @Autowired BookingRepository bookings; @Autowired PaymentRepository payments; @Autowired NotificationService notifications;

  String n, player, admin; User playerUser; long facilityId, courtId;

  @BeforeEach void setUp() throws Exception {
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.33, 123.9));
    n = UUID.randomUUID().toString().substring(0, 6);
    playerUser = user("dp-" + n, Role.PLAYER); player = jwt.generate(playerUser);
    admin = jwt.generate(user("da-" + n, Role.FACILITY_ADMIN));
    facilityId = raw(call("POST", "/api/facilities", admin, Map.of("name", "Data Hub " + n, "phone", "09170000005", "address", "5 D St", "city", "Cebu City"))
      .andExpect(status().isCreated())).get("facility_id").asLong();
    courtId = raw(call("POST", "/api/facilities/" + facilityId + "/courts", admin, Map.of("court_name", "D1", "sport_type", "Tennis", "is_indoor", true, "rental_rate", 100))
      .andExpect(status().isCreated())).get("court_id").asLong();
  }

  @Test void growingListsArePaged() throws Exception {
    // 3 bookings: confirm each straight away (a player can hold only a few unpaid bookings)
    LocalDate day = LocalDate.now(MANILA).plusDays(3);
    JsonNode slots = raw(call("GET", "/api/courts/" + courtId + "/slots?date=" + day, player, null).andExpect(status().isOk()));
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      long id = raw(call("POST", "/api/bookings", player, Map.of("courtId", courtId, "slotIds", List.of(slots.get(i).get("slot_id").asLong())))
        .andExpect(status().isCreated())).get("booking_id").asLong();
      call("POST", "/api/facility-bookings/" + id + "/confirm", admin, null).andExpect(status().isOk());
      ids.add(id);
    }
    call("POST", "/api/bookings/" + ids.get(2) + "/cancel", player, null).andExpect(status().isOk());

    // My bookings: page shape, tab counts, page size, order (current: soonest first)
    JsonNode cur = raw(call("GET", "/api/bookings/mine?view=current&size=1", player, null).andExpect(status().isOk()));
    assertThat(cur.get("items")).hasSize(1);
    assertThat(cur.get("items").get(0).get("booking_id").asLong()).isEqualTo(ids.get(0));
    assertThat(cur.get("page").asInt()).isZero();
    assertThat(cur.get("size").asInt()).isEqualTo(1);
    assertThat(cur.get("total_items").asLong()).isEqualTo(2);
    assertThat(cur.get("total_pages").asInt()).isEqualTo(2);
    assertThat(cur.get("current_count").asLong()).isEqualTo(2);
    assertThat(cur.get("previous_count").asLong()).isEqualTo(1);
    JsonNode second = raw(call("GET", "/api/bookings/mine?view=current&size=1&page=1", player, null));
    assertThat(second.get("items").get(0).get("booking_id").asLong()).isEqualTo(ids.get(1));
    JsonNode prev = raw(call("GET", "/api/bookings/mine?view=previous", player, null));
    assertThat(prev.get("items").findValuesAsText("booking_id")).containsExactly(String.valueOf(ids.get(2)));
    assertThat(raw(call("GET", "/api/bookings/mine?view=current&page=5", player, null)).get("items")).isEmpty();   // past the end: empty, not an error

    // Limits: size 1 – 100, page ≥ 0, known views only
    call("GET", "/api/bookings/mine?size=101", player, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.size").exists());
    call("GET", "/api/bookings/mine?size=0", player, null).andExpect(status().isBadRequest());
    call("GET", "/api/bookings/mine?page=-1", player, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.page").exists());
    call("GET", "/api/bookings/mine?view=someday", player, null).andExpect(status().isBadRequest());
    call("GET", "/api/facility-bookings?size=500", admin, null).andExpect(status().isBadRequest());
    call("GET", "/api/payments/mine?size=500", player, null).andExpect(status().isBadRequest());
    call("GET", "/api/notifications?size=500", player, null).andExpect(status().isBadRequest());

    // Booking records: paged, totals over every match
    JsonNode recs = raw(call("GET", "/api/facility-bookings?period=all&size=2", admin, null).andExpect(status().isOk()));
    assertThat(recs.get("items")).hasSize(2);
    assertThat(recs.get("total_items").asLong()).isEqualTo(3);
    assertThat(recs.get("total_pages").asInt()).isEqualTo(2);
    assertThat(recs.has("paid_total") && recs.has("refund_due_total") && recs.has("refund_due_count")).isTrue();

    // Payments: paged, with summary totals
    JsonNode pays = raw(call("GET", "/api/payments/mine", player, null).andExpect(status().isOk()));
    assertThat(pays.get("items")).isEmpty();
    assertThat(pays.get("paid_count").asLong()).isZero();

    // Notifications: paged, newest first, unread filter
    for (int i = 0; i < 3; i++) notifications.send(playerUser, Notification.Type.CHANGE, "Note " + i + " " + n);
    JsonNode notes = raw(call("GET", "/api/notifications?size=2", player, null).andExpect(status().isOk()));
    assertThat(notes.get("items")).hasSize(2);
    assertThat(notes.get("items").get(0).get("message").asText()).isEqualTo("Note 2 " + n);
    long all = notes.get("total_items").asLong();
    long firstId = notes.get("items").get(0).get("notification_id").asLong();
    call("POST", "/api/notifications/" + firstId + "/read", player, null).andExpect(status().isOk());
    assertThat(raw(call("GET", "/api/notifications?unread=true&size=100", player, null)).get("total_items").asLong()).isEqualTo(all - 1);
  }

  /** Database rules hold even if application code is bypassed. */
  @Test void databaseConstraints(){
    Court c = courts.findById(courtId).orElseThrow();
    c.setRentalRate(BigDecimal.ZERO);
    assertThatThrownBy(() -> courts.saveAndFlush(c)).isInstanceOf(DataIntegrityViolationException.class);   // ck_court_values

    User dup = new User(); dup.setFullName("Dup"); dup.setEmail("dp-" + n + "@test.local"); dup.setPasswordHash("x"); dup.setRole(Role.PLAYER);
    assertThatThrownBy(() -> users.saveAndFlush(dup)).isInstanceOf(DataIntegrityViolationException.class);   // unique email

    User longName = new User(); longName.setFullName("x".repeat(101)); longName.setEmail("ln-" + n + "@test.local"); longName.setPasswordHash("x"); longName.setRole(Role.PLAYER);
    assertThatThrownBy(() -> users.saveAndFlush(longName)).isInstanceOf(DataIntegrityViolationException.class);   // varchar(100)
  }

  /** Removing a court never deletes booking history; with upcoming bookings it is refused. */
  @Test void removingACourtKeepsHistory() throws Exception {
    LocalDate day = LocalDate.now(MANILA).plusDays(2);
    JsonNode slots = raw(call("GET", "/api/courts/" + courtId + "/slots?date=" + day, player, null));
    long id = raw(call("POST", "/api/bookings", player, Map.of("courtId", courtId, "slotIds", List.of(slots.get(0).get("slot_id").asLong()))))
      .get("booking_id").asLong();
    call("DELETE", "/api/courts/" + courtId, admin, null).andExpect(status().isConflict());
    call("POST", "/api/bookings/" + id + "/cancel", player, null).andExpect(status().isOk());
    call("DELETE", "/api/courts/" + courtId, admin, null).andExpect(status().is2xxSuccessful());
    assertThat(courts.findById(courtId)).get().extracting(Court::isRemoved).isEqualTo(true);   // soft delete
    assertThat(bookings.findById(id)).isPresent();                                            // history kept
    call("GET", "/api/bookings/" + id, player, null).andExpect(status().isOk()).andExpect(jsonPath("$.court.court_name").value("D1"));
  }

  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private ResultActions call(String method, String url, String token, Object body) throws Exception {
    var req = switch (method) { case "POST" -> post(url); case "DELETE" -> delete(url); default -> get(url); };
    req.header("Authorization", "Bearer " + token);
    if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    return mvc.perform(req);
  }
  /** The response as sent (pages are NOT unwrapped here, unlike the other tests). */
  private JsonNode raw(ResultActions r) throws Exception { return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)); }
}
