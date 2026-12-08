package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Weather for outdoor courts (FR-036 – FR-040) from the OpenWeatherMap 5-day / 3-hour forecast
 * (GET /data/2.5/forecast?lat=&lon=&units=metric&appid=), using the court's facility coordinates (FR-037).
 * Picks the 3-hour block covering the selected date and time (FR-038) and returns temperature, rain and conditions
 * (FR-039). Every problem becomes a status with a message the page shows (FR-040); this service never throws for them:
 *   OK · INDOOR (no forecast needed) · PAST · NOT_YET (beyond the ~5-day forecast) · NOT_CONFIGURED (no key) ·
 *   UNAVAILABLE (key rejected, service down, timeout).
 * Forecasts are cached per location for app.weather.cache-minutes (default 30); failures for 1 minute.
 * The API key is only sent to OpenWeatherMap and is never logged (errors log only their type).
 */
@Service
public class WeatherService {
  private static final Logger log = LoggerFactory.getLogger(WeatherService.class);
  private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

  /** One 3-hour forecast block, times in the facility's local time. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record Block(String date, String from, String to, double temperatureC, double feelsLikeC, String condition, String description,
                      String icon, int rainChance, double rainMm, int windKph, int humidity) {}

  /** status: OK | INDOOR | PAST | NOT_YET | NOT_CONFIGURED | UNAVAILABLE. forecast = the block for date + time; day = all blocks of that date. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record WeatherDto(String status, String message, String date, String time, Block forecast, List<Block> day,
                           boolean approximateLocation, Instant updatedAt) {}

  private record Cached(Instant at, List<Entry> entries) {}
  private record Entry(Instant dt, double temp, double feels, String main, String description, String icon, double pop, double rain, double wind, int humidity) {}

  private final CourtService courts; private final AppClock clock; private final RestClient http;
  private final String apiKey; private final long cacheMinutes;
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();

  public WeatherService(CourtService courts, AppClock clock, String apiKey, String apiUrl, long cacheMinutes){
    this(courts, clock, apiKey, apiUrl, cacheMinutes, 5000, 10000);
  }

  @Autowired
  public WeatherService(CourtService courts, AppClock clock,
                        @Value("${app.weather.api-key:}") String apiKey,
                        @Value("${app.weather.api-url:https://api.openweathermap.org}") String apiUrl,
                        @Value("${app.weather.cache-minutes:30}") long cacheMinutes,
                        @Value("${app.weather.connect-timeout-ms:5000}") int connectMs,
                        @Value("${app.weather.read-timeout-ms:10000}") int readMs){
    this.courts = courts; this.clock = clock; this.apiKey = apiKey.trim(); this.cacheMinutes = cacheMinutes;
    this.http = RestClient.builder().baseUrl(apiUrl.replaceAll("/+$", "")).requestFactory(Outbound.timeouts(connectMs, readMs)).build();
  }

  @PostConstruct void report(){
    log.info(apiKey.isEmpty() ? "Weather: OPENWEATHER_API_KEY not set. Forecasts show as not available."
                              : "Weather: OpenWeatherMap forecasts on.");
  }

  /** OPENWEATHER_API_KEY is set (system admin service status). */
  public boolean configured(){ return !apiKey.isEmpty(); }

  /** The forecast for a court at a date and (optional) time, e.g. 18:00 or 18:00:00. */
  @Transactional(readOnly = true)
  public WeatherDto forCourt(Long courtId, LocalDate date, LocalTime time){
    Court c = courts.active(courtId);
    Facility f = c.getFacility();
    LocalDate day = date != null ? date : clock.today();
    LocalDateTime now = clock.localNow();
    // No time picked: now for today, midday for other days.
    LocalDateTime at = LocalDateTime.of(day, time != null ? time : day.equals(now.toLocalDate()) ? now.toLocalTime() : LocalTime.NOON);
    String t = time == null ? null : time.format(HM);
    boolean approx = !f.isGeocoded();

    if (c.isIndoor())
      return new WeatherDto("INDOOR", "This is an indoor court, so the weather won't affect your game.", day.toString(), t, null, List.of(), approx, null);
    if (at.isBefore(now.minusHours(3)))
      return new WeatherDto("PAST", "This time has already passed, so there's no forecast for it.", day.toString(), t, null, List.of(), approx, null);
    if (apiKey.isEmpty())
      return unavailable("NOT_CONFIGURED", day, t, approx);

    Cached data = fetch(f.getLatitude(), f.getLongitude());
    if (data == null || data.entries().isEmpty()) return unavailable("UNAVAILABLE", day, t, approx);

    ZoneId zone = clock.zone();
    List<Block> blocks = data.entries().stream().filter(e -> e.dt().atZone(zone).toLocalDate().equals(day)).map(e -> block(e, zone)).toList();
    Instant target = at.atZone(zone).toInstant();
    Entry last = data.entries().get(data.entries().size() - 1);
    if (target.isAfter(last.dt().plus(Duration.ofHours(3))))
      return new WeatherDto("NOT_YET", "The forecast only reaches about 5 days ahead. Check again closer to "
        + day.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)) + ".", day.toString(), t, null, blocks, approx, data.at());
    // The block covering the target time (blocks start every 3 hours); before the first block, the first one.
    Entry pick = data.entries().get(0);
    for (Entry e : data.entries()) if (!e.dt().isAfter(target)) pick = e;
    return new WeatherDto("OK", null, day.toString(), t, block(pick, zone), blocks, approx, data.at());
  }

  private WeatherDto unavailable(String status, LocalDate day, String t, boolean approx){
    return new WeatherDto(status, "Forecast unavailable right now. Check a weather app before you go.", day.toString(), t, null, List.of(), approx, null);
  }

  /** Cached forecast for a location (rounded to ~1 km), or null if OpenWeatherMap can't be used right now. */
  private Cached fetch(double lat, double lon){
    String key = String.format(Locale.US, "%.2f,%.2f", lat, lon);
    Cached hit = cache.get(key);
    Instant now = clock.now();
    if (hit != null) {
      long ttl = hit.entries().isEmpty() ? 1 : cacheMinutes;   // failures are retried after a minute
      if (hit.at().plus(Duration.ofMinutes(ttl)).isAfter(now)) return hit.entries().isEmpty() ? null : hit;
    }
    long t0 = Outbound.start();
    try {
      JsonNode r = http.get().uri("/data/2.5/forecast?lat={lat}&lon={lon}&units=metric&appid={key}",
        String.format(Locale.US, "%.4f", lat), String.format(Locale.US, "%.4f", lon), apiKey).retrieve().body(JsonNode.class);
      List<Entry> entries = new ArrayList<>();
      for (JsonNode e : r.path("list")) {
        JsonNode w = e.path("weather").path(0);
        entries.add(new Entry(Instant.ofEpochSecond(e.path("dt").asLong()), e.path("main").path("temp").asDouble(), e.path("main").path("feels_like").asDouble(),
          w.path("main").asText("—"), w.path("description").asText(""), w.path("icon").asText(""), e.path("pop").asDouble(0),
          e.path("rain").path("3h").asDouble(0), e.path("wind").path("speed").asDouble(0), e.path("main").path("humidity").asInt()));
      }
      entries.sort(Comparator.comparing(Entry::dt));
      Cached fresh = new Cached(now, entries);
      cache.put(key, fresh);
      return entries.isEmpty() ? null : fresh;
    } catch (RestClientResponseException e) {
      Outbound.failed(log, "OpenWeatherMap", "forecast", e, t0, e.getStatusCode().value() == 401 ? "key rejected or not active yet" : null);
    } catch (RuntimeException e) {   // timeout, unreachable, empty or non-JSON body; the exception message would contain the URL with the key
      Outbound.failed(log, "OpenWeatherMap", "forecast", e, t0, null);
    }
    cache.put(key, new Cached(now, List.of()));
    return null;
  }

  private static Block block(Entry e, ZoneId zone){
    ZonedDateTime from = e.dt().atZone(zone);
    return new Block(from.toLocalDate().toString(), from.format(HM), from.plusHours(3).format(HM), round1(e.temp()), round1(e.feels()), e.main(),
      e.description(), e.icon(), (int) Math.round(e.pop() * 100), round1(e.rain()), (int) Math.round(e.wind() * 3.6), e.humidity());
  }
  private static double round1(double v){ return Math.round(v * 10) / 10.0; }
}
