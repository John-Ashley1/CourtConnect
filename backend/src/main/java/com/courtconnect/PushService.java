package com.courtconnect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;

/**
 * FR-055 / FR-056: push tokens and delivery.
 *  - register / unregister a device's token (only for the signed-in user; a token moves to whoever registers it last);
 *  - push(): called by NotificationService for every notification. It runs after the surrounding transaction commits
 *    (so a rolled-back change never sends a push) and on a background thread (so pages don't wait for Firebase).
 */
@Service
public class PushService {
  private static final Logger log = LoggerFactory.getLogger(PushService.class);
  static final int MAX_DEVICES = 10;

  private final PushTokenRepository tokens; private final PushSender sender; private final TaskExecutor executor; private final AppClock clock;
  private final TransactionTemplate tx;
  public PushService(PushTokenRepository tokens, PushSender sender, @Qualifier("applicationTaskExecutor") TaskExecutor executor, AppClock clock, TransactionTemplate tx){
    this.tokens = tokens; this.sender = sender; this.executor = executor; this.clock = clock; this.tx = tx; }

  public boolean enabled(){ return sender.enabled(); }

  @Transactional
  public void register(User me, String token, String device){
    String t = token == null ? "" : token.trim();
    if (t.length() < 20 || t.length() > 512) throw new ApiException(HttpStatus.BAD_REQUEST, "token", "That isn't a valid push token.");
    String d = device == null ? null : device.trim().substring(0, Math.min(120, device.trim().length()));
    PushToken existing = tokens.findByToken(t).orElse(null);
    if (existing != null) {   // same device: keep it, refresh it, and move it to this user (someone else may have used the browser before)
      existing.setUser(me); existing.setDevice(d); existing.touch(clock.now());
      return;
    }
    List<PushToken> mine = tokens.findByUserOrderByLastSeenAtDesc(me);
    if (mine.size() >= MAX_DEVICES) tokens.deleteAll(mine.subList(MAX_DEVICES - 1, mine.size()));   // keep the most recent devices
    tokens.save(new PushToken(me, t, d));
  }

  /** Signing out on this device, or turning push off: forget its token (only if it is the caller's). */
  @Transactional
  public void unregister(User me, String token){
    if (token == null || token.isBlank()) return;
    tokens.findByToken(token.trim()).filter(t -> t.getUser().getId().equals(me.getId())).ifPresent(tokens::delete);
  }

  /** After a password change or reset every session ends, so every device stops getting pushes too. */
  @Transactional
  public void forgetAllDevices(User user){ tokens.deleteByUser(user); }

  @Transactional(readOnly = true)
  public int deviceCount(User me){ return (int) tokens.countByUser(me); }

  /** Sends a push to all of the user's devices once the current transaction has committed. */
  public void push(User to, String title, String body, String link, String tag){
    if (to == null || !sender.enabled()) return;
    Long userId = to.getId();
    Runnable job = () -> executor.execute(() -> deliver(userId, title, body, link, tag));
    if (TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit(){ job.run(); }
      });
    else job.run();
  }

  /** Background thread (no request transaction): look up the devices, send, and forget tokens Firebase rejects. */
  void deliver(Long userId, String title, String body, String link, String tag){
    try {
      List<String> list = tokens.findTokensOfUser(userId);
      if (list.isEmpty()) return;
      Map<String, String> data = new LinkedHashMap<>();
      data.put("title", title); data.put("body", body); data.put("link", link == null ? "/" : link); data.put("tag", tag == null ? "courtconnect" : tag);
      List<String> dead = sender.send(list, data);
      if (!dead.isEmpty()) tx.executeWithoutResult(s -> tokens.deleteByTokenIn(dead));
    } catch (RuntimeException e) {
      log.warn("Push: delivery failed ({}).", e.getClass().getSimpleName());
    }
  }
}
