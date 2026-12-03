package com.courtconnect;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * FR-036 – FR-040 with the real WeatherService against a local stand-in for OpenWeatherMap's 5-day / 3-hour forecast
 * (same JSON shape). Forecast blocks are generated from "now", so the tests work at any time.
 */
class WeatherServiceTest {
  static final ZoneId MANILA = ZoneId.of("Asia/Manila");
  HttpServer server;
  final List<String> requests = Collections.synchronizedList(new ArrayList<>());
  volatile int status = 200;
  final AppClock clock = new AppClock("Asia/Manila");
  final CourtService courts = mock(CourtService.class);
  Court outdoor, indoor;

  @BeforeEach void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/data/2.5/forecast", ex -> {
      requests.add(ex.getRequestURI().getRawQuery());
      byte[] out = (status == 200 ? forecastJson() : "{\"cod\":401,\"message\":\"Invalid API key.\"}").getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-Type", "application/json");
      ex.sendResponseHeaders(status, out.length); ex.getResponseBody().write(out); ex.close();
    });
    server.start();
    Facility f = new Facility(); f.setName("Hub"); f.setLatitude(10.3345); f.setLongitude(123.9107);
    outdoor = new Court(); outdoor.setFacility(f); outdoor.setIndoor(false);
    indoor = new Court(); indoor.setFacility(f); indoor.setIndoor(true);
    when(courts.active(1L)).thenReturn(outdoor);
    when(courts.active(2L)).thenReturn(indoor);
  }
  @AfterEach void stop(){ server.stop(0); }

  WeatherService service(String key){ return new WeatherService(courts, clock, key, "http://127.0.0.1:" + server.getAddress().getPort(), 30); }

  /** 40 blocks every 3 hours (UTC grid), starting with the block that contains "now", like the real API. */
  static String forecastJson(){
    long now = Instant.now().getEpochSecond(), start = now - Math.floorMod(now, 3 * 3600);
    StringBuilder s = new StringBuilder("{\"cod\":\"200\",\"cnt\":40,\"list\":[");
    for (int i = 0; i < 40; i++) {
      long dt = start + i * 3L * 3600;
      int hourUtc = (int) ((dt / 3600) % 24);
      String rain = i % 2 == 0 ? ",\"rain\":{\"3h\":1.37}" : "";
      s.append(i == 0 ? "" : ",").append(String.format(java.util.Locale.US,
        "{\"dt\":%d,\"main\":{\"temp\":%d.26,\"feels_like\":%d.9,\"humidity\":78},\"weather\":[{\"id\":500,\"main\":\"Rain\",\"description\":\"light rain\",\"icon\":\"10d\"}],"
        + "\"wind\":{\"speed\":4.2},\"pop\":0.64%s,\"dt_txt\":\"x\"}", dt, 20 + hourUtc, 21 + hourUtc, rain));
    }
    return s.append("],\"city\":{\"name\":\"Cebu City\",\"timezone\":28800}}").toString();
  }

  @Test void picksTheBlockCoveringTheSelectedTime() {
    LocalDate tomorrow = LocalDate.now(MANILA).plusDays(1);
    WeatherService.WeatherDto w = service("k3y").forCourt(1L, tomorrow, LocalTime.of(18, 0));
    assertThat(w.status()).isEqualTo("OK");
    // Manila is UTC+8 and blocks start every 3 h on the UTC grid → local blocks 02, 05, 08, 11, 14, 17, 20, 23
    assertThat(w.forecast().from()).isEqualTo("17:00");
    assertThat(w.forecast().to()).isEqualTo("20:00");
    assertThat(w.forecast().date()).isEqualTo(tomorrow.toString());
    assertThat(w.forecast().temperatureC()).isEqualTo(29.3);          // 20 + 9 (09:00 UTC) + .26 → one decimal
    assertThat(w.forecast().rainChance()).isEqualTo(64);
    assertThat(w.forecast().windKph()).isEqualTo(15);                  // 4.2 m/s
    assertThat(w.forecast().condition()).isEqualTo("Rain");
    assertThat(w.forecast().icon()).isEqualTo("10d");
    assertThat(w.day()).hasSize(8).allSatisfy(b -> assertThat(b.date()).isEqualTo(tomorrow.toString()));
    assertThat(w.time()).isEqualTo("18:00");
    // Request: the facility's coordinates, metric units, the key as appid
    assertThat(requests.get(0)).contains("lat=10.3345").contains("lon=123.9107").contains("units=metric").contains("appid=k3y");
  }

  @Test void cachesPerLocation() {
    WeatherService s = service("k3y");
    s.forCourt(1L, LocalDate.now(MANILA).plusDays(1), LocalTime.of(8, 0));
    s.forCourt(1L, LocalDate.now(MANILA).plusDays(2), LocalTime.of(16, 0));
    assertThat(requests).hasSize(1);
  }

  @Test void indoorPastAndTooFarAhead() {
    WeatherService s = service("k3y");
    assertThat(s.forCourt(2L, LocalDate.now(MANILA).plusDays(1), LocalTime.NOON).status()).isEqualTo("INDOOR");
    assertThat(s.forCourt(1L, LocalDate.now(MANILA).minusDays(1), LocalTime.NOON).status()).isEqualTo("PAST");
    assertThat(requests).isEmpty();
    WeatherService.WeatherDto far = s.forCourt(1L, LocalDate.now(MANILA).plusDays(7), LocalTime.NOON);
    assertThat(far.status()).isEqualTo("NOT_YET");
    assertThat(far.message()).contains("about 5 days ahead");
    // No time: today → the current block
    assertThat(s.forCourt(1L, null, null).status()).isEqualTo("OK");
  }

  @Test void missingOrRejectedKeyOrOutageIsNotAvailable() {
    WeatherService.WeatherDto none = service("").forCourt(1L, LocalDate.now(MANILA).plusDays(1), LocalTime.NOON);
    assertThat(none.status()).isEqualTo("NOT_CONFIGURED");
    assertThat(none.message()).contains("isn't available right now");
    assertThat(requests).isEmpty();

    status = 401;
    WeatherService s = service("bad");
    WeatherService.WeatherDto rejected = s.forCourt(1L, LocalDate.now(MANILA).plusDays(1), LocalTime.NOON);
    assertThat(rejected.status()).isEqualTo("UNAVAILABLE");
    assertThat(rejected.message()).contains("isn't available right now");
    s.forCourt(1L, LocalDate.now(MANILA).plusDays(1), LocalTime.NOON);
    assertThat(requests).hasSize(1);   // the failure is remembered for a minute, no hammering

    WeatherService down = new WeatherService(courts, clock, "k3y", "http://127.0.0.1:1", 30);
    assertThat(down.forCourt(1L, LocalDate.now(MANILA).plusDays(1), LocalTime.NOON).status()).isEqualTo("UNAVAILABLE");
  }

  @Test void approximateFacilityLocationIsFlagged() {
    outdoor.getFacility().setGeocoded(false);
    assertThat(service("k3y").forCourt(1L, LocalDate.now(MANILA).plusDays(1), LocalTime.NOON).approximateLocation()).isTrue();
  }
}
