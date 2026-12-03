package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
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
 */
@Component
public class Geocoder {
  public record Position(double latitude, double longitude) {}
  /** Used when neither the address nor its city can be found. */
  public static final Position CEBU_CITY = new Position(10.3157, 123.8854);
  private static final Logger log = LoggerFactory.getLogger(Geocoder.class);
  private static final int CACHE_SIZE = 500;

  private final RestClient http; private final long minIntervalMs;
  private long lastCallAt = 0;
  /** query → result (empty = Nominatim answered "not found"). Oldest entries are dropped after CACHE_SIZE. */
  private final Map<String, Optional<Position>> cache = new LinkedHashMap<>(64, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<String, Optional<Position>> e){ return size() > CACHE_SIZE; }
  };

  public Geocoder(@Value("${app.geocoding.nominatim-url:https://nominatim.openstreetmap.org}") String baseUrl,
                  @Value("${spring.mail.username:}") String contact,
                  @Value("${app.geocoding.min-interval-ms:1100}") long minIntervalMs){
    SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(8000); f.setReadTimeout(10000);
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
    waitForTurn();
    JsonNode r;
    try {
      r = http.get().uri("/search?format=json&limit=1&countrycodes=ph&q={q}", query).retrieve().body(JsonNode.class);
    } catch (RestClientException e) {
      log.warn("Geocoding (Nominatim) unavailable: {}", e.getClass().getSimpleName());
      return null;   // not cached: try again next time
    }
    Optional<Position> found = r != null && r.isArray() && !r.isEmpty()
      ? Optional.of(new Position(r.get(0).path("lat").asDouble(), r.get(0).path("lon").asDouble()))
      : Optional.empty();
    synchronized (cache) { cache.put(key, found); }
    return found.orElse(null);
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
