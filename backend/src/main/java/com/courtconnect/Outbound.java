package com.courtconnect;
import org.slf4j.Logger;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * Shared rules for calls from the backend to outside services (Xendit, OpenWeatherMap, Nominatim; SMTP and Firebase
 * use their own clients but log the same way):
 *  - every call has a connect and a read timeout, set in application.properties (app.*.connect-timeout-ms / read-timeout-ms);
 *  - a failure is logged as one line: service, operation, HTTP status (or what went wrong), duration.
 *    Never the URL (OpenWeatherMap's has the key in it), headers (Xendit's has the key) or the exception message
 *    (it can contain the URL).
 */
final class Outbound {
  private Outbound(){}

  static SimpleClientHttpRequestFactory timeouts(int connectMs, int readMs){
    SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(Math.max(1, connectMs)); f.setReadTimeout(Math.max(1, readMs));
    return f;
  }

  static long start(){ return System.nanoTime(); }
  static long ms(long start){ return (System.nanoTime() - start) / 1_000_000; }

  /** What went wrong, safe to log: "HTTP 503", "timeout", "connection refused", "unknown host", "invalid response" … */
  static String outcome(Throwable e){
    if (e instanceof RestClientResponseException r) return "HTTP " + r.getStatusCode().value();
    Throwable c = e instanceof ResourceAccessException && e.getCause() != null ? e.getCause() : e;
    if (c instanceof SocketTimeoutException) return "timeout";
    if (c instanceof ConnectException) return "connection refused";
    if (c instanceof UnknownHostException) return "unknown host";
    if (e instanceof ResourceAccessException) return "unreachable (" + c.getClass().getSimpleName() + ")";
    return "invalid response (" + e.getClass().getSimpleName() + ")";
  }

  /** e.g. "External call failed: service=Xendit op=create-invoice status=timeout duration=10012ms" */
  static void failed(Logger log, String service, String op, Throwable e, long start, String detail){
    log.warn("External call failed: service={} op={} status={} duration={}ms{}", service, op, outcome(e), ms(start),
      detail == null || detail.isBlank() ? "" : " detail=" + detail);
  }
}
