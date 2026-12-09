package com.courtconnect;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.*;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * FR-056: delivers push messages through Firebase Cloud Messaging with the Firebase Admin SDK.
 * Turned on only when FIREBASE_CREDENTIALS points to a service-account JSON file (kept outside the project, never
 * committed). Without it, enabled() is false and nothing is sent; in-app notifications still work.
 * Messages are data-only (title, body, link, tag): the app's service worker shows them, so no Firebase code or
 * config is needed in the service worker.
 */
@Component
public class PushSender {
  private static final Logger log = LoggerFactory.getLogger(PushSender.class);
  /** Firebase error codes meaning the token will never work again. */
  private static final Set<MessagingErrorCode> DEAD = EnumSet.of(MessagingErrorCode.UNREGISTERED, MessagingErrorCode.INVALID_ARGUMENT, MessagingErrorCode.SENDER_ID_MISMATCH);

  private final String credentialsPath;
  private FirebaseMessaging messaging;

  private final int connectMs, readMs;

  public PushSender(@Value("${app.push.credentials:}") String credentialsPath,
                    @Value("${app.push.connect-timeout-ms:5000}") int connectMs, @Value("${app.push.read-timeout-ms:10000}") int readMs){
    this.credentialsPath = credentialsPath.trim(); this.connectMs = connectMs; this.readMs = readMs; }

  @PostConstruct void init(){
    if (credentialsPath.isEmpty()) { log.info("Push: FIREBASE_CREDENTIALS not set. Push notifications are off; in-app notifications still work."); return; }
    Path p = Path.of(credentialsPath);
    if (!Files.isReadable(p)) { log.warn("Push: the FIREBASE_CREDENTIALS file can't be read. Push notifications are off."); return; }
    try (InputStream in = new FileInputStream(p.toFile())) {
      FirebaseOptions options = FirebaseOptions.builder().setCredentials(GoogleCredentials.fromStream(in))
        .setConnectTimeout(connectMs).setReadTimeout(readMs).build();
      FirebaseApp app = FirebaseApp.getApps().stream().filter(a -> a.getName().equals("courtconnect")).findFirst()
        .orElseGet(() -> FirebaseApp.initializeApp(options, "courtconnect"));
      messaging = FirebaseMessaging.getInstance(app);
      log.info("Push: Firebase Cloud Messaging on.");
    } catch (Exception e) {
      log.warn("Push: Firebase could not start ({}). Push notifications are off.", e.getClass().getSimpleName());
    }
  }

  public boolean enabled(){ return messaging != null; }

  /** Sends the same data message to each token; returns the tokens Firebase says are no longer valid. */
  public List<String> send(List<String> tokens, Map<String, String> data){
    if (messaging == null || tokens.isEmpty()) return List.of();
    List<Message> msgs = tokens.stream().map(t -> Message.builder().setToken(t).putAllData(data)
      .setWebpushConfig(WebpushConfig.builder().putHeader("Urgency", "high").putHeader("TTL", "86400").build()).build()).toList();
    List<String> dead = new ArrayList<>();
    long t0 = Outbound.start();
    try {
      BatchResponse r = messaging.sendEach(msgs);
      for (int i = 0; i < r.getResponses().size(); i++) {
        SendResponse sr = r.getResponses().get(i);
        if (!sr.isSuccessful() && sr.getException() != null && DEAD.contains(sr.getException().getMessagingErrorCode())) dead.add(tokens.get(i));
      }
      if (r.getFailureCount() > 0) log.info("Push: {} of {} messages not delivered ({} tokens removed).", r.getFailureCount(), msgs.size(), dead.size());
    } catch (FirebaseMessagingException e) {
      log.warn("External call failed: service=Firebase op=send-push status={} duration={}ms", e.getMessagingErrorCode(), Outbound.ms(t0));
    } catch (RuntimeException e) {   // network trouble surfaces here too; push is best effort, in-app notifications are already saved
      Outbound.failed(log, "Firebase", "send-push", e, t0, null);
    }
    return dead;
  }
}
