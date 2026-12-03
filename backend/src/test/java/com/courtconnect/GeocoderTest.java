package com.courtconnect;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-010 with the real Geocoder against a local stand-in for Nominatim: request format, User-Agent with the contact
 * address, 1 request per second, caching (found and not found), and outages (null, not cached).
 */
class GeocoderTest {
  HttpServer server;
  final List<String[]> calls = Collections.synchronizedList(new ArrayList<>());   // { query, user-agent, time }
  volatile int status = 200;

  @BeforeEach void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/search", ex -> {
      String raw = ex.getRequestURI().getRawQuery(), q = "";
      for (String kv : raw.split("&")) if (kv.startsWith("q=")) q = URLDecoder.decode(kv.substring(2), StandardCharsets.UTF_8);
      calls.add(new String[]{ raw, q, ex.getRequestHeaders().getFirst("User-Agent"), String.valueOf(System.currentTimeMillis()) });
      String body = q.startsWith("Nowhere") ? "[]" : "[{\"lat\":\"10.3300\",\"lon\":\"123.9000\",\"display_name\":\"x\"}]";
      byte[] out = body.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-Type", "application/json");
      ex.sendResponseHeaders(status, status == 200 ? out.length : -1);
      if (status == 200) ex.getResponseBody().write(out);
      ex.close();
    });
    server.start();
  }
  @AfterEach void stop(){ server.stop(0); }
  String url(){ return "http://127.0.0.1:" + server.getAddress().getPort(); }

  @Test void looksUpWithPolicyHeadersAndCaches() {
    Geocoder g = new Geocoder(url(), "courtconnect.test@gmail.com", 0);
    Geocoder.Position p = g.locate("12 Gorordo Ave, Lahug", "Cebu City");
    assertThat(p.latitude()).isEqualTo(10.33);
    assertThat(p.longitude()).isEqualTo(123.9);
    String[] c = calls.get(0);
    assertThat(c[0]).contains("format=json").contains("limit=1").contains("countrycodes=ph");
    assertThat(c[1]).isEqualTo("12 Gorordo Ave, Lahug, Cebu City, Philippines");
    assertThat(c[2]).isEqualTo("CourtConnect/1.0 (school project; courtconnect.test@gmail.com)");
    // Same address (any spacing/case) → cached, no new request
    g.locate("12  gorordo ave, lahug", "CEBU CITY");
    assertThat(calls).hasSize(1);
    // Not found → null, and also cached
    assertThat(g.locate("Nowhere 999", "Cebu City")).isNull();
    assertThat(g.locate("Nowhere 999", "Cebu City")).isNull();
    assertThat(calls).hasSize(2);
    // City only (for approximate locations)
    assertThat(g.locateCity("Mandaue City")).isNotNull();
    assertThat(calls.get(2)[1]).isEqualTo("Mandaue City, Philippines");
  }

  @Test void noContactMeansPlainUserAgent() {
    new Geocoder(url(), " ", 0).locate("1 St", "Cebu City");
    assertThat(calls.get(0)[2]).isEqualTo("CourtConnect/1.0 (school project)");
  }

  @Test void spacesRequestsAtLeastOneSecondApart() {
    Geocoder g = new Geocoder(url(), "", 1100);
    g.locate("1 A St", "Cebu City"); g.locate("2 B St", "Cebu City"); g.locate("3 C St", "Cebu City");
    assertThat(calls).hasSize(3);
    long t0 = Long.parseLong(calls.get(0)[3]), t1 = Long.parseLong(calls.get(1)[3]), t2 = Long.parseLong(calls.get(2)[3]);
    assertThat(t1 - t0).isGreaterThanOrEqualTo(1000);
    assertThat(t2 - t1).isGreaterThanOrEqualTo(1000);
  }

  @Test void outagesReturnNullAndAreNotCached() {
    Geocoder g = new Geocoder(url(), "", 0);
    status = 503;
    assertThat(g.locate("5 Old St", "Cebu City")).isNull();
    status = 200;
    assertThat(g.locate("5 Old St", "Cebu City")).isNotNull();   // tried again, now found
    assertThat(calls).hasSize(2);
    assertThat(new Geocoder("http://127.0.0.1:1", "", 0).locate("1 St", "Cebu City")).isNull();   // nothing listening
  }
}
