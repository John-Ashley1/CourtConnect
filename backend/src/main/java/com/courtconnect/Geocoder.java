package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * FR-010: turns a facility's address into latitude/longitude with OpenStreetMap Nominatim (free, no API key).
 * Never throws: an address Nominatim doesn't know, or Nominatim being unreachable, returns null and the caller
 * saves an approximate location instead (FacilityService).
 *
 * Nominatim usage policy (https://operations.osmfoundation.org/policies/nominatim/):
 *  - identify the app: User-Agent "CourtConnect/1.0 (school project; <MAIL_USERNAME>)";
 *  - at most 1 request per second: calls are spaced by app.geocoding.min-interval-ms (default 1100 ms);
 *  - cache results: the same address (found or not found) is never looked up twice while the server runs.
 *    Failures (service down) are not cached, so a later attempt can succeed.
 *  - after a failure (down, timeout, odd answer) lookups return null at once for app.geocoding.pause-after-outage-ms
 *    (default 60 s), so a facility save never waits for two timeouts and Nominatim isn't hammered while it is down.
 */
@Component
public class Geocoder {
  public record Position(double latitude, double longitude) {}
  /** Used when neither the address nor its city can be found. */
  public static final Position CEBU_CITY = new Position(10.3157, 123.8854);
  private static final Logger log = LoggerFactory.getLogger(Geocoder.class);
  private static final int CACHE_SIZE = 500;

  private final RestClient http; private final long minIntervalMs; private final long pauseAfterOutageMs;
  private long lastCallAt = 0;
  /** After an outage, lookups answer "unavailable" straight away until then (no second timeout for the city lookup). */
  private volatile long pausedUntil = 0;
  /** query → result (empty = Nominatim answered "not found"). Oldest entries are dropped after CACHE_SIZE. */
  private final Map<String, Optional<Position>> cache = new LinkedHashMap<>(64, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<String, Optional<Position>> e){ return size() > CACHE_SIZE; }
  };

  public Geocoder(String baseUrl, String contact, long minIntervalMs){ this(baseUrl, contact, minIntervalMs, 5000, 10000, 0); }

  @Autowired
  public Geocoder(@Value("${app.geocoding.nominatim-url:https://nominatim.openstreetmap.org}") String baseUrl,
                  @Value("${spring.mail.username:}") String contact,
                  @Value("${app.geocoding.min-interval-ms:1100}") long minIntervalMs,
                  @Value("${app.geocoding.connect-timeout-ms:5000}") int connectMs,
                  @Value("${app.geocoding.read-timeout-ms:10000}") int readMs,
                  @Value("${app.geocoding.pause-after-outage-ms:60000}") long pauseAfterOutageMs){
    this.pauseAfterOutageMs = Math.max(0, pauseAfterOutageMs);
    var f = Outbound.timeouts(connectMs, readMs);
    String agent = "CourtConnect/1.0 (school project" + (contact == null || contact.isBlank() ? "" : "; " + contact.trim()) + ")";
    this.http = RestClient.builder().baseUrl(baseUrl.replaceAll("/+$", "")).requestFactory(f)
      .defaultHeader("User-Agent", agent).defaultHeader("Accept-Language", "en").build();
    this.minIntervalMs = Math.max(0, minIntervalMs);
  }

  /** The address's position, or null if Nominatim doesn't know it or can't be reached. */
  public Position locate(String street, String city){ return search(street + ", " + city + ", Philippines"); }

  /** The city's position (for an approximate location), or null. */
  public Position locateCity(String city){ return search(city + ", Philippines"); }

  private Position search(String query){
    String key = query.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    synchronized (cache) { if (cache.containsKey(key)) return cache.get(key).orElse(null); }
    if (System.currentTimeMillis() < pausedUntil) return null;   // down a moment ago: approximate location right away
    waitForTurn();
    long t0 = Outbound.start();
    Optional<Position> found;
    try {
      JsonNode r = http.get().uri("/search?format=json&limit=1&countrycodes=ph&q={q}", query).retrieve().body(JsonNode.class);
      if (r == null || !r.isArray()) throw new IllegalStateException("not a result list");
      found = r.isEmpty() ? Optional.empty() : Optional.of(position(r.get(0)));
    } catch (RuntimeException e) {   // error answer, timeout, unreachable, or an answer that isn't a result list
      Outbound.failed(log, "Nominatim", "search", e, t0, null);   // the address is not logged
      pausedUntil = System.currentTimeMillis() + pauseAfterOutageMs;
      return null;   // not cached: try again next time
    }
    synchronized (cache) { cache.put(key, found); }
    return found.orElse(null);
  }

  /** A result's lat/lon; a missing or impossible value counts as an unusable answer (not as "found at 0,0"). */
  private static Position position(JsonNode n){
    double lat = Double.parseDouble(n.path("lat").asText("x")), lon = Double.parseDouble(n.path("lon").asText("x"));
    if (Math.abs(lat) > 90 || Math.abs(lon) > 180) throw new IllegalStateException("coordinates out of range");
    return new Position(lat, lon);
  }

  /** Spaces requests at least minIntervalMs apart (Nominatim allows 1 per second). */
  private void waitForTurn(){
    synchronized (this) {
      long wait = lastCallAt + minIntervalMs - System.currentTimeMillis();
      if (wait > 0) {
        try { Thread.sleep(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
      }
      lastCallAt = System.currentTimeMillis();
    }
  }
}
