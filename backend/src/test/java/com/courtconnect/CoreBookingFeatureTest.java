package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Hardening (branch test/core-feature-tests): the core booking feature end to end through the REST API
 * (Spring Boot Test + MockMvc, H2 test database), plus the outside services it depends on.
 *
 * Xendit and OpenWeatherMap are switched ON here (test key values) and pointed at a local stand-in server
 * that can be made slow or broken, so the real clients, timeouts and error handling are exercised.
 */
@SpringBootTest @AutoConfigureMockMvc
class CoreBookingFeatureTest {
  static final ZoneId MANILA = ZoneId.of("Asia/Manila");

  // ---------- stand-in for api.xendit.co and api.openweathermap.org ----------
  static final HttpServer STUB;
  static volatile String mode = "down";   // down: 503 · slow: answers after 3 s (clients give up after 500 ms)
  static {
    try {
      STUB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      STUB.setExecutor(Executors.newCachedThreadPool());
      STUB.createContext("/", ex -> {
        try {
          if (mode.equals("slow")) Thread.sleep(3000);
          byte[] out = "{\"error_code\":\"SERVER_ERROR\",\"message\":\"down\"}".getBytes(StandardCharsets.UTF_8);
          ex.getResponseHeaders().add("Content-Type", "application/json");
          ex.sendResponseHeaders(503, out.length); ex.getResponseBody().write(out);
        } catch (InterruptedException | IOException ignored) {
        } finally { ex.close(); }
      });
      STUB.start();
    } catch (IOException e) { throw new IllegalStateException(e); }
  }
  @AfterAll static void stopStub(){ STUB.stop(0); }

  @DynamicPropertySource static void outsideServices(DynamicPropertyRegistry r){
    String url = "http://127.0.0.1:" + STUB.getAddress().getPort();
    r.add("app.xendit.secret-key", () -> "xnd_development_corebookingtest");
    r.add("app.xendit.api-url", () -> url);
    r.add("app.xendit.connect-timeout-ms", () -> 500);
    r.add("app.xendit.read-timeout-ms", () -> 500);
    r.add("app.weather.api-key", () -> "corebookingtestkey");
    r.add("app.weather.api-url", () -> url);
    r.add("app.weather.connect-timeout-ms", () -> 500);
    r.add("app.weather.read-timeout-ms", () -> 500);
  }

  @MockBean Geocoder geocoder;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder; @Autowired JwtService jwt;
  @Autowired BookingRepository bookings; @Autowired PaymentRepository payments;

  String n, player, otherPlayer, admin, otherAdmin; long courtId, outdoorCourtId; LocalDate day;

  @BeforeEach void setUp() throws Exception {
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.33, 123.9));
    mode = "down";
    n = UUID.randomUUID().toString().substring(0, 6);
    player = jwt.generate(user("cp-" + n, Role.PLAYER));
    otherPlayer = jwt.generate(user("cq-" + n, Role.PLAYER));
    admin = jwt.generate(user("ca-" + n, Role.FACILITY_ADMIN));
    otherAdmin = jwt.generate(user("cb-" + n, Role.FACILITY_ADMIN));
    long facility = body(call("POST", "/api/facilities", admin, Map.of("name", "Core Hub " + n, "phone", "09170000007", "address", "7 Core St", "city", "Cebu City"))
      .andExpect(status().isCreated())).get("facility_id").asLong();
    courtId = body(call("POST", "/api/facilities/" + facility + "/courts", admin, Map.of("court_name", "C1", "sport_type", "Badminton", "is_indoor", true, "rental_rate", 200))
      .andExpect(status().isCreated())).get("court_id").asLong();
    outdoorCourtId = body(call("POST", "/api/facilities/" + facility + "/courts", admin, Map.of("court_name", "C2", "sport_type", "Tennis", "is_indoor", false, "rental_rate", 300))
      .andExpect(status().isCreated())).get("court_id").asLong();
    day = LocalDate.now(MANILA).plusDays(2);
  }

  // 1. Valid request
  @Test void bookingAnAvailableSlotIsCreated() throws Exception {
    long slot = slotId(courtId, 0);
    JsonNode b = body(call("POST", "/api/bookings", player, Map.of("courtId", courtId, "slotIds", List.of(slot)))
      .andExpect(status().isCreated())
      .andExpect(jsonPath("$.status").value("PENDING"))
      .andExpect(jsonPath("$.qr_code").value(containsString("CC-")))
      .andExpect(jsonPath("$.total_fee").value(200.0)));
    assertThat(slotStatus(courtId, 0)).isEqualTo("PENDING");   // held for this player
    call("GET", "/api/bookings/" + b.get("booking_id").asLong(), player, null).andExpect(status().isOk());
    assertThat(body(call("GET", "/api/bookings/mine?view=current", player, null)).get("total_items").asLong()).isEqualTo(1);
  }

  // 2. Invalid request
  @Test void invalidBookingRequestIs400WithFieldErrors() throws Exception {
    call("POST", "/api/bookings", player, Map.of())
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.courtId").value("Choose a court."))
      .andExpect(jsonPath("$.fieldErrors.slotIds").value("Pick at least one time slot."));
    call("POST", "/api/bookings", player, Map.of("courtId", courtId, "slotIds", List.of(1, 2, 3, 4, 5)))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.fieldErrors.slotIds").value("You can book up to 4 slots at a time."));
    mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + player).contentType(MediaType.APPLICATION_JSON).content("{not json"))
      .andExpect(status().isBadRequest());
    assertThat(body(call("GET", "/api/bookings/mine", player, null)).get("total_items").asLong()).isZero();   // nothing was booked
  }

  // 3. Unauthenticated
  @Test void bookingWithoutSigningInIs401() throws Exception {
    long slot = slotId(courtId, 0);
    mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("courtId", courtId, "slotIds", List.of(slot)))))
      .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Sign in to continue."));
    mvc.perform(get("/api/bookings/mine").header("Authorization", "Bearer not-a-real-token")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/payments/checkout").contentType(MediaType.APPLICATION_JSON).content("{\"bookingId\":1}")).andExpect(status().isUnauthorized());
    assertThat(slotStatus(courtId, 0)).isEqualTo("AVAILABLE");
  }

  // 4. Another user's record
  @Test void anotherUsersBookingAndPaymentAreNotFound() throws Exception {
    long id = book(player, courtId, 0);
    call("GET", "/api/bookings/" + id, otherPlayer, null).andExpect(status().isNotFound());
    call("GET", "/api/bookings/" + id + "/history", otherPlayer, null).andExpect(status().isNotFound());
    call("POST", "/api/bookings/" + id + "/cancel", otherPlayer, null).andExpect(status().isNotFound());
    call("POST", "/api/payments/checkout", otherPlayer, Map.of("bookingId", id)).andExpect(status().isNotFound());
    call("POST", "/api/payments/" + id + "/verify", otherPlayer, null).andExpect(status().isNotFound());
    call("POST", "/api/facility-bookings/" + id + "/confirm", otherAdmin, null).andExpect(status().isNotFound());   // not their facility
    assertThat(body(call("GET", "/api/payments/mine", otherPlayer, null)).get("items")).isEmpty();
    assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo(Booking.Status.PENDING);   // untouched
  }

  // 5. External system failure: Xendit down or too slow
  @Test void xenditDownOrSlowGivesAClearErrorAndNoCharge() throws Exception {
    long id = book(player, courtId, 0);
    for (String m : List.of("down", "slow")) {
      mode = m;
      long t0 = System.nanoTime();
      call("POST", "/api/payments/checkout", player, Map.of("bookingId", id))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.message").value(XenditClient.UNAVAILABLE));
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).as(m).isLessThan(Duration.ofSeconds(2));   // gave up after the timeout
    }
    assertThat(payments.findFirstByBookingOrderByIdDesc(bookings.findById(id).orElseThrow())).isEmpty();   // no payment recorded
    call("GET", "/api/bookings/" + id, player, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));   // still held
    assertThat(slotStatus(courtId, 0)).isEqualTo("PENDING");
    call("GET", "/api/payments/config", player, null).andExpect(status().isOk());   // the rest of the app keeps working
  }

  // 5b. External system failure: OpenWeatherMap down or too slow
  @Test void weatherDownOrSlowIsForecastUnavailableAndBookingStillWorks() throws Exception {
    for (String m : List.of("down", "slow")) {
      mode = m;
      call("GET", "/api/courts/" + outdoorCourtId + "/weather?date=" + day.plusDays(m.equals("down") ? 0 : 1) + "&time=18:00", player, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UNAVAILABLE"))
        .andExpect(jsonPath("$.message").value(containsString("Forecast unavailable")));
    }
    book(player, outdoorCourtId, 0);   // booking doesn't depend on the forecast
  }

  // Double booking
  @Test void doubleBookingIs409() throws Exception {
    book(player, courtId, 0);
    call("POST", "/api/bookings", otherPlayer, Map.of("courtId", courtId, "slotIds", List.of(slotId(courtId, 0))))
      .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("Sorry")));
    // Booking it again yourself is also refused
    call("POST", "/api/bookings", player, Map.of("courtId", courtId, "slotIds", List.of(slotId(courtId, 0)))).andExpect(status().isConflict());
  }

  /** Two players press Book on the same free slot at the same moment: exactly one gets it. */
  @Test void simultaneousBookingsOfTheSameSlotGiveExactlyOneBooking() throws Exception {
    long slot = slotId(courtId, 1);
    String req = json.writeValueAsString(Map.of("courtId", courtId, "slotIds", List.of(slot)));
    CountDownLatch go = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    List<Future<Integer>> results = new ArrayList<>();
    for (String token : List.of(player, otherPlayer))
      results.add(pool.submit(() -> { go.await();
        return mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(req))
          .andReturn().getResponse().getStatus(); }));
    go.countDown();
    List<Integer> codes = new ArrayList<>();
    for (Future<Integer> f : results) codes.add(f.get(30, TimeUnit.SECONDS));
    pool.shutdown();
    assertThat(codes).containsExactlyInAnyOrder(201, 409);
  }

  // Cancel rules
  @Test void cancelRules() throws Exception {
    long id = book(player, courtId, 0);
    // The player's own upcoming booking: cancelled, the slot is free again
    call("POST", "/api/bookings/" + id + "/cancel", player, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    assertThat(slotStatus(courtId, 0)).isEqualTo("AVAILABLE");
    // Cancelling twice: 409
    call("POST", "/api/bookings/" + id + "/cancel", player, null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("already cancelled")));
    // Someone else can now book that slot
    book(otherPlayer, courtId, 0);

    // A booking that has already started can't be cancelled (by the player or the facility)
    long started = book(player, courtId, 2);
    Booking b = bookings.findById(started).orElseThrow();
    b.setSlotDate(LocalDate.now(MANILA).minusDays(1)); b.setPaymentDeadline(Instant.now().plusSeconds(600));
    bookings.save(b);
    call("POST", "/api/bookings/" + started + "/cancel", player, null).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("already started")));
    call("POST", "/api/facility-bookings/" + started + "/cancel", admin, null).andExpect(status().isConflict());

    // The facility can cancel an upcoming booking at its own court
    long byFacility = book(player, courtId, 3);
    call("POST", "/api/facility-bookings/" + byFacility + "/cancel", admin, null).andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("CANCELLED"));
  }

  // Role check
  @Test void playersCantUseFacilityAdminEndpointsAndAdminsCantBook() throws Exception {
    long id = book(player, courtId, 0);
    call("GET", "/api/facility-bookings", player, null).andExpect(status().isForbidden());
    call("POST", "/api/facility-bookings/" + id + "/confirm", player, null).andExpect(status().isForbidden());
    call("POST", "/api/facility-bookings/" + id + "/cancel", player, null).andExpect(status().isForbidden());
    call("POST", "/api/slots/" + slotId(courtId, 1) + "/block", player, Map.of("reason", "Maintenance")).andExpect(status().isForbidden());
    call("POST", "/api/bookings", admin, Map.of("courtId", courtId, "slotIds", List.of(slotId(courtId, 1)))).andExpect(status().isForbidden());
    assertThat(bookings.findById(id).orElseThrow().getStatus()).isEqualTo(Booking.Status.PENDING);
    // …while the facility admin can confirm it
    call("POST", "/api/facility-bookings/" + id + "/confirm", admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
  }

  // ---------- helpers ----------
  private long book(String token, long court, int slotIndex) throws Exception {
    return body(call("POST", "/api/bookings", token, Map.of("courtId", court, "slotIds", List.of(slotId(court, slotIndex))))
      .andExpect(status().isCreated())).get("booking_id").asLong();
  }
  private JsonNode slots(long court) throws Exception {
    return body(call("GET", "/api/courts/" + court + "/slots?date=" + day, player, null).andExpect(status().isOk()));
  }
  private long slotId(long court, int i) throws Exception { return slots(court).get(i).get("slot_id").asLong(); }
  private String slotStatus(long court, int i) throws Exception { return slots(court).get(i).get("status").asText(); }

  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private ResultActions call(String method, String url, String token, Object payload) throws Exception {
    var req = method.equals("POST") ? post(url) : get(url);
    req.header("Authorization", "Bearer " + token);
    if (payload != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
    return mvc.perform(req);
  }
  private JsonNode body(ResultActions r) throws Exception {
    return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }
}
