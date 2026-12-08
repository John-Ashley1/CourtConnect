package com.courtconnect;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Hardening (branch hardening/integration-resilience): every outside service being slow, down, or answering garbage.
 * One local stand-in server plays all of them. Clients get short timeouts (300 ms) so a "slow" service is a timeout.
 * Checks: no exception escapes except the friendly payment message, nothing waits past the timeout, the log line has
 * service/op/status/duration, and keys and full URLs never reach the log.
 */
@ExtendWith(OutputCaptureExtension.class)
class IntegrationResilienceTest {
  static final String XENDIT_KEY = "xnd_development_SECRETKEY123", WEATHER_KEY = "owmSECRETKEY456";
  HttpServer server;
  volatile String mode = "ok";   // ok | slow | garbage | empty | error
  final AtomicInteger hits = new AtomicInteger();

  @BeforeEach void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext("/", ex -> {
      hits.incrementAndGet();
      try {
        if (mode.equals("slow")) Thread.sleep(2000);
        int status = mode.equals("error") ? 503 : 200;
        String body = switch (mode) { case "garbage" -> "<html>Service Unavailable</html>"; case "empty" -> ""; case "error" -> "{\"message\":\"down\"}"; default -> "[]"; };
        byte[] out = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", mode.equals("garbage") ? "text/html" : "application/json");
        ex.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
        if (out.length > 0) ex.getResponseBody().write(out);
      } catch (Exception ignored) {
      } finally { ex.close(); }
    });
    server.start();
  }
  @AfterEach void stop(){ server.stop(0); }
  String url(){ return "http://127.0.0.1:" + server.getAddress().getPort(); }
  static final String DOWN = "http://127.0.0.1:1";   // nothing listens there

  // ---------- Xendit ----------
  XenditClient xendit(String base){ return new XenditClient(XENDIT_KEY, base, 300, 300); }

  @Test void xenditSlowDownOrGarbageGivesThePaymentMessage(CapturedOutput log) {
    for (String m : List.of("slow", "garbage", "empty", "error")) {
      mode = m;
      long t0 = System.nanoTime();
      assertThatThrownBy(() -> xendit(url()).getInvoice("inv_1")).isInstanceOf(ApiException.class).hasMessage(XenditClient.UNAVAILABLE);
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).as(m).isLessThan(Duration.ofMillis(1500));   // never waits for the slow server
    }
    assertThatThrownBy(() -> xendit(DOWN).createInvoice("x", java.math.BigDecimal.TEN, "d", 900, "s", "f", List.of()))
      .hasMessage(XenditClient.UNAVAILABLE);
    assertThat(XenditClient.UNAVAILABLE).contains("Try again later or ask the facility");

    assertThat(log.getOut()).contains("service=Xendit op=get-invoice status=timeout duration=")
      .contains("service=Xendit op=get-invoice status=HTTP 503")
      .contains("service=Xendit op=get-invoice status=invalid response")
      .contains("service=Xendit op=create-invoice status=connection refused")
      .doesNotContain(XENDIT_KEY).doesNotContain("/v2/invoices/inv_1");
  }

  // ---------- OpenWeatherMap ----------
  @Test void weatherSlowDownOrGarbageIsForecastUnavailable(CapturedOutput log) {
    CourtService courts = mock(CourtService.class);
    Facility f = new Facility(); f.setName("Hub"); f.setLatitude(10.33); f.setLongitude(123.91); f.setGeocoded(true);
    Court c = new Court(); c.setFacility(f); c.setIndoor(false);
    when(courts.active(1L)).thenReturn(c);
    LocalDate tomorrow = LocalDate.now(ZoneId.of("Asia/Manila")).plusDays(1);

    for (String m : List.of("slow", "garbage", "empty", "error")) {
      mode = m;
      WeatherService w = new WeatherService(courts, new AppClock("Asia/Manila"), WEATHER_KEY, url(), 30, 300, 300);
      long t0 = System.nanoTime();
      WeatherService.WeatherDto d = w.forCourt(1L, tomorrow, LocalTime.NOON);
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).as(m).isLessThan(Duration.ofMillis(1500));
      assertThat(d.status()).as(m).isEqualTo("UNAVAILABLE");
      assertThat(d.message()).startsWith("Forecast unavailable");
    }
    assertThat(new WeatherService(courts, new AppClock("Asia/Manila"), WEATHER_KEY, DOWN, 30, 300, 300).forCourt(1L, tomorrow, LocalTime.NOON).status())
      .isEqualTo("UNAVAILABLE");

    assertThat(log.getOut()).contains("service=OpenWeatherMap op=forecast status=timeout")
      .contains("service=OpenWeatherMap op=forecast status=HTTP 503")
      .contains("service=OpenWeatherMap op=forecast status=connection refused")
      .doesNotContain(WEATHER_KEY).doesNotContain("appid=");   // the key is in the URL, so the URL is never logged
  }

  // ---------- Nominatim ----------
  @Test void geocodingFailureMeansApproximateLocationWithoutWaitingTwice(CapturedOutput log) {
    for (String m : List.of("slow", "garbage", "error")) {
      mode = m;
      Geocoder g = new Geocoder(url(), "", 0, 300, 300, 0);
      long t0 = System.nanoTime();
      assertThat(g.locate("1 Main St", "Cebu City")).as(m).isNull();   // the caller saves an approximate location
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).as(m).isLessThan(Duration.ofMillis(1500));
    }
    // After an outage, the city lookup that follows doesn't wait for another timeout
    mode = "slow"; hits.set(0);
    Geocoder paused = new Geocoder(url(), "", 0, 300, 300, 60_000);
    assertThat(paused.locate("2 Main St", "Cebu City")).isNull();
    long t0 = System.nanoTime();
    assertThat(paused.locateCity("Cebu City")).isNull();
    assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofMillis(100));
    assertThat(hits.get()).isEqualTo(1);

    assertThat(log.getOut()).contains("service=Nominatim op=search status=timeout")
      .contains("service=Nominatim op=search status=HTTP 503")
      .doesNotContain("1 Main St");   // addresses aren't logged
  }

  // ---------- Gmail SMTP (reset email) ----------
  @Test @SuppressWarnings("unchecked")
  void resetEmailFailureIsLoggedWithoutTheLink(CapturedOutput log) {
    JavaMailSender mail = mock(JavaMailSender.class);
    doThrow(new MailSendException("535 Authentication failed for courtconnect@gmail.com")).when(mail).send(any(SimpleMailMessage.class));
    ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(mail);
    ResetLinkSender sender = new ResetLinkSender(provider, "smtp.gmail.com", "courtconnect@gmail.com", new SyncTaskExecutor());

    User u = new User(); u.setFullName("Ana"); u.setEmail("ana.player@example.com");
    String link = "http://localhost:5173/reset-password?token=SECRET-RESET-TOKEN";
    sender.send(u, link, Duration.ofMinutes(30));   // no exception: the forgot-password answer stays generic

    verify(mail).send(any(SimpleMailMessage.class));
    assertThat(log.getOut()).contains("service=SMTP op=send-reset-email status=MailSendException")
      .contains("to=a***@example.com")
      .doesNotContain("SECRET-RESET-TOKEN").doesNotContain("ana.player@example.com");
    assertThat(ResetLinkSender.mask("x")).isEqualTo("***");
  }
}
