package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The real XenditClient against a local stand-in for api.xendit.co: request format, auth header, parsing, errors. */
class XenditClientTest {
  HttpServer server; final List<String[]> seen = new ArrayList<>();   // method, path, auth, body
  int status = 200; String reply = "{}";

  @BeforeEach void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> {
      seen.add(new String[]{ ex.getRequestMethod(), ex.getRequestURI().getPath(), ex.getRequestHeaders().getFirst("Authorization"),
        new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8) });
      byte[] out = reply.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-Type", "application/json");
      ex.sendResponseHeaders(status, out.length); ex.getResponseBody().write(out); ex.close();
    });
    server.start();
  }
  @AfterEach void stop(){ server.stop(0); }

  XenditClient client(String key){ return new XenditClient(key, "http://127.0.0.1:" + server.getAddress().getPort()); }

  @Test void createsInvoiceWithGcashMayaAndCards() throws Exception {
    reply = "{\"id\":\"inv_123\",\"external_id\":\"CC-1\",\"status\":\"PENDING\",\"amount\":500,\"invoice_url\":\"https://checkout-staging.xendit.co/web/inv_123\"}";
    var inv = client("xnd_development_abc").createInvoice("CC-1", new BigDecimal("500.00"), "Court A", 900,
      "http://localhost:5173/player/checkout/1?paid=1", "http://localhost:5173/player/checkout/1?cancelled=1",
      List.of(Map.of("name", "Court A", "quantity", 1, "price", new BigDecimal("500.00"))));
    assertThat(inv.id()).isEqualTo("inv_123");
    assertThat(inv.invoiceUrl()).endsWith("/inv_123");
    assertThat(inv.paid()).isFalse();

    String[] req = seen.get(0);
    assertThat(req[0] + " " + req[1]).isEqualTo("POST /v2/invoices");
    assertThat(req[2]).isEqualTo("Basic " + Base64.getEncoder().encodeToString("xnd_development_abc:".getBytes(StandardCharsets.UTF_8)));
    JsonNode body = new ObjectMapper().readTree(req[3]);
    assertThat(body.get("amount").decimalValue()).isEqualByComparingTo("500");
    assertThat(body.get("currency").asText()).isEqualTo("PHP");
    assertThat(body.get("invoice_duration").asLong()).isEqualTo(900);
    assertThat(body.get("payment_methods").toString()).isEqualTo("[\"GCASH\",\"PAYMAYA\",\"CREDIT_CARD\"]");
    assertThat(body.get("success_redirect_url").asText()).endsWith("?paid=1");
    assertThat(body.get("failure_redirect_url").asText()).endsWith("?cancelled=1");
  }

  @Test void readsPaidInvoiceAndExpires() {
    reply = "{\"id\":\"inv_9\",\"status\":\"PAID\",\"amount\":250,\"payment_method\":\"EWALLET\",\"payment_channel\":\"GCASH\",\"payment_id\":\"ewc_1\",\"paid_at\":\"2026-11-27T10:00:00.000Z\"}";
    var inv = client("xnd_development_abc").getInvoice("inv_9");
    assertThat(inv.paid()).isTrue();
    assertThat(inv.paymentId()).isEqualTo("ewc_1");
    assertThat(PaymentService.methodLabel(inv)).isEqualTo("GCash");
    assertThat(seen.get(0)[0] + " " + seen.get(0)[1]).isEqualTo("GET /v2/invoices/inv_9");

    reply = "{\"id\":\"inv_9\",\"status\":\"EXPIRED\",\"amount\":250}";
    assertThat(client("xnd_development_abc").expireInvoice("inv_9").expired()).isTrue();
    assertThat(seen.get(1)[0] + " " + seen.get(1)[1]).isEqualTo("POST /invoices/inv_9/expire!");
  }

  @Test void errorsBecomeFriendlyMessages() {
    status = 401; reply = "{\"error_code\":\"INVALID_API_KEY\",\"message\":\"API key is invalid\"}";
    assertThatThrownBy(() -> client("xnd_development_bad").getInvoice("x")).isInstanceOf(ApiException.class)
      .hasMessage(XenditClient.UNAVAILABLE).hasMessageNotContaining("XENDIT_SECRET_KEY").hasMessageNotContaining("xnd_development_bad");
    status = 400; reply = "{\"error_code\":\"API_VALIDATION_ERROR\",\"message\":\"amount must be at least 1\"}";
    assertThatThrownBy(() -> client("xnd_development_abc").getInvoice("x")).hasMessage(XenditClient.UNAVAILABLE);   // Xendit's own text goes to the log only
    assertThat(client("").enabled()).isFalse();
    assertThat(client("  ").enabled()).isFalse();
  }
}
