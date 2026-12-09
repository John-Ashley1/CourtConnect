package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Xendit Invoice API (https://docs.xendit.co/apidocs/create-invoice), test mode with an xnd_development_… key.
 * The secret key comes from XENDIT_SECRET_KEY and is only ever sent to Xendit (Basic auth); it is never logged.
 */
@Component
public class XenditClient {
  private static final Logger log = LoggerFactory.getLogger(XenditClient.class);
  /** Payment methods offered on Xendit's checkout page: GCash, Maya and cards. */
  static final List<String> METHODS = List.of("GCASH", "PAYMAYA", "CREDIT_CARD");

  /** The parts of a Xendit invoice CourtConnect uses. status: PENDING | PAID | SETTLED | EXPIRED. */
  public record Invoice(String id, String externalId, String status, BigDecimal amount, String invoiceUrl,
                        String paymentMethod, String paymentChannel, String paymentId, Instant paidAt) {
    public boolean paid(){ return "PAID".equals(status) || "SETTLED".equals(status); }
    public boolean expired(){ return "EXPIRED".equals(status); }

    /** Reads an invoice from the API response or from a callback body (same field names). */
    public static Invoice from(JsonNode n){
      String paidAt = text(n, "paid_at");
      return new Invoice(text(n, "id"), text(n, "external_id"), text(n, "status"),
        n.hasNonNull("amount") ? n.get("amount").decimalValue() : null, text(n, "invoice_url"),
        text(n, "payment_method"), text(n, "payment_channel"), text(n, "payment_id"),
        paidAt == null ? null : Instant.parse(paidAt));
    }
    private static String text(JsonNode n, String f){ return n.hasNonNull(f) && !n.get(f).asText().isBlank() ? n.get(f).asText() : null; }
  }

  private final String secretKey; private final RestClient http;

  /** What players see whenever Xendit can't be used (down, slow, key rejected, unexpected answer). */
  static final String UNAVAILABLE = "Online payment is unavailable right now. Try again later or ask the facility to confirm your booking. You haven't been charged.";

  public XenditClient(String secretKey, String apiUrl){ this(secretKey, apiUrl, 5000, 10000); }

  @Autowired
  public XenditClient(@Value("${app.xendit.secret-key:}") String secretKey, @Value("${app.xendit.api-url:https://api.xendit.co}") String apiUrl,
                      @Value("${app.xendit.connect-timeout-ms:5000}") int connectMs, @Value("${app.xendit.read-timeout-ms:10000}") int readMs){
    this.secretKey = secretKey.trim();
    this.http = RestClient.builder().baseUrl(apiUrl).requestFactory(Outbound.timeouts(connectMs, readMs))
      .defaultHeaders(h -> { if (!this.secretKey.isEmpty()) h.setBasicAuth(this.secretKey, ""); })
      .build();
  }

  @PostConstruct void report(){
    if (secretKey.isEmpty()) log.info("Xendit: XENDIT_SECRET_KEY not set. Online payment is off; facility administrators confirm bookings.");
    else if (secretKey.startsWith("xnd_development_")) log.info("Xendit: online payment on (test mode).");
    else log.warn("Xendit: XENDIT_SECRET_KEY is not a test key (xnd_development_…). CourtConnect is meant to run Xendit in test mode.");
  }

  public boolean enabled(){ return !secretKey.isEmpty(); }

  /** POST /v2/invoices. The invoice expires after durationSeconds (the booking's payment deadline). */
  public Invoice createInvoice(String externalId, BigDecimal amount, String description, long durationSeconds,
                               String successUrl, String failureUrl, List<Map<String,Object>> items){
    Map<String,Object> body = new LinkedHashMap<>();
    body.put("external_id", externalId);
    body.put("amount", amount);
    body.put("currency", "PHP");
    body.put("description", description);
    body.put("invoice_duration", durationSeconds);
    body.put("payment_methods", METHODS);
    body.put("success_redirect_url", successUrl);
    body.put("failure_redirect_url", failureUrl);
    body.put("items", items);
    return call("create-invoice", () -> Invoice.from(http.post().uri("/v2/invoices").contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class)));
  }

  /** GET /v2/invoices/{id}: the current status, straight from Xendit. */
  public Invoice getInvoice(String id){
    return call("get-invoice", () -> Invoice.from(http.get().uri("/v2/invoices/{id}", id).retrieve().body(JsonNode.class)));
  }

  /** POST /invoices/{id}/expire!: closes an unpaid invoice so it can't be paid any more. */
  public Invoice expireInvoice(String id){
    return call("expire-invoice", () -> Invoice.from(http.post().uri("/invoices/{id}/expire!", id).retrieve().body(JsonNode.class)));
  }

  /**
   * Runs one request. Every failure (an error answer, no answer within the timeouts, unreachable, or an answer that
   * isn't an invoice) becomes a 502 with the same message for the player. The details go to the log: operation,
   * status, duration and Xendit's error code/message, never the key or headers.
   */
  private <T> T call(String op, Supplier<T> request){
    long t0 = Outbound.start();
    T result;
    try { result = request.get(); }
    catch (RestClientResponseException e) {
      String detail = "";
      try { JsonNode err = new com.fasterxml.jackson.databind.ObjectMapper().readTree(e.getResponseBodyAsString());
            detail = (err.path("error_code").asText() + " " + err.path("message").asText()).trim(); } catch (Exception ignored) {}
      int st = e.getStatusCode().value();
      if (st == 401 || st == 403) detail += " (key rejected: check XENDIT_SECRET_KEY)";   // the setting's name goes to the log, not to players
      Outbound.failed(log, "Xendit", op, e, t0, detail);
      throw new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
    } catch (RuntimeException e) {   // timeout, unreachable, empty or non-JSON body, unreadable field
      Outbound.failed(log, "Xendit", op, e, t0, null);
      throw new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
    }
    log.debug("Xendit {} ok in {}ms", op, Outbound.ms(t0));
    return result;
  }
}
