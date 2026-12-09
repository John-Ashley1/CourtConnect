package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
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

  public XenditClient(@Value("${app.xendit.secret-key:}") String secretKey, @Value("${app.xendit.api-url:https://api.xendit.co}") String apiUrl){
    this.secretKey = secretKey.trim();
    SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(10000); f.setReadTimeout(20000);
    this.http = RestClient.builder().baseUrl(apiUrl).requestFactory(f)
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
    return call(() -> Invoice.from(http.post().uri("/v2/invoices").contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class)));
  }

  /** GET /v2/invoices/{id}: the current status, straight from Xendit. */
  public Invoice getInvoice(String id){
    return call(() -> Invoice.from(http.get().uri("/v2/invoices/{id}", id).retrieve().body(JsonNode.class)));
  }

  /** POST /invoices/{id}/expire!: closes an unpaid invoice so it can't be paid any more. */
  public Invoice expireInvoice(String id){
    return call(() -> Invoice.from(http.post().uri("/invoices/{id}/expire!", id).retrieve().body(JsonNode.class)));
  }

  private <T> T call(Supplier<T> request){
    try { return request.get(); }
    catch (RestClientResponseException e) {
      String code = "", message = "";
      try { JsonNode err = new com.fasterxml.jackson.databind.ObjectMapper().readTree(e.getResponseBodyAsString());
            code = err.path("error_code").asText(); message = err.path("message").asText(); } catch (Exception ignored) {}
      log.warn("Xendit answered {} {}: {}", e.getStatusCode().value(), code, message);
      if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403)
        { log.warn("Xendit rejected the server's key: check XENDIT_SECRET_KEY.");   // the setting's name goes to the log, not to players
        throw new ApiException(HttpStatus.BAD_GATEWAY, "Online payment isn't available right now. You haven't been charged."); }
      if (e.getStatusCode().value() == 400 && !message.isBlank())
        throw new ApiException(HttpStatus.BAD_GATEWAY, "Xendit couldn't create the payment: " + message + " You haven't been charged.");
      throw new ApiException(HttpStatus.BAD_GATEWAY, "Xendit couldn't process the request. You haven't been charged. Try again.");
    } catch (RestClientException e) {
      log.warn("Xendit unreachable: {}", e.getClass().getSimpleName());
      throw new ApiException(HttpStatus.BAD_GATEWAY, "Xendit isn't responding. You haven't been charged. Try again.");
    }
  }
}
