package com.courtconnect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import java.time.Duration;

/**
 * Delivers the reset link by email when MAIL_HOST is configured (e.g. Gmail SMTP); without MAIL_HOST (local
 * development) the link is printed in the backend console instead.
 *
 * Resilience: the email is sent in the background after the reset token is saved, so "forgot password" answers at once
 * with its generic message whether Gmail is fast, slow or down (and its response time doesn't hint whether the
 * account exists). SMTP connect/read/write timeouts are in application.properties. If sending fails, the error is
 * logged (service, status, duration, masked address); the link itself is never logged then, because it works as a
 * password. The user can ask for a new link after the cooldown.
 */
@Component
public class ResetLinkSender {
  private static final Logger log = LoggerFactory.getLogger(ResetLinkSender.class);
  private final ObjectProvider<JavaMailSender> mail; private final String host; private final String from; private final TaskExecutor executor;

  public ResetLinkSender(ObjectProvider<JavaMailSender> mail, @Value("${spring.mail.host:}") String host, @Value("${app.mail.from:}") String from,
                         @Qualifier("applicationTaskExecutor") TaskExecutor executor){
    this.mail = mail; this.host = host; this.from = from; this.executor = executor; }

  public void send(User u, String link, Duration ttl){
    JavaMailSender sender = mail.getIfAvailable();
    if (!StringUtils.hasText(host) || sender == null) { printLink(u.getEmail(), link, ttl); return; }
    SimpleMailMessage m = message(u.getFullName(), u.getEmail(), link, ttl);
    Runnable job = () -> deliver(sender, m, u.getEmail());
    // After the token is committed (a link that arrives must work); straight away when there is no transaction.
    if (TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit(){ executor.execute(job); }
      });
    else executor.execute(job);
  }

  private void deliver(JavaMailSender sender, SimpleMailMessage m, String to){
    long t0 = Outbound.start();
    try {
      sender.send(m);
      log.info("Password reset email sent to {} in {}ms", mask(to), Outbound.ms(t0));
    } catch (RuntimeException e) {   // MailException: auth rejected, timeout, server down…
      log.error("External call failed: service=SMTP op=send-reset-email status={} duration={}ms to={}",
        e.getClass().getSimpleName(), Outbound.ms(t0), mask(to));
    }
  }

  private SimpleMailMessage message(String name, String to, String link, Duration ttl){
    SimpleMailMessage m = new SimpleMailMessage();
    if (StringUtils.hasText(from)) m.setFrom(from.contains("<") ? from : "CourtConnect <" + from + ">");
    m.setTo(to);
    m.setSubject("Reset your CourtConnect password");
    m.setText("""
      Hi %s,

      We received a request to reset the password for your CourtConnect account.
      Open this link to choose a new password (it works once and expires in %d minutes):

      %s

      If you didn't ask for this, you can ignore this email — your password won't change.

      — CourtConnect
      """.formatted(name, ttl.toMinutes(), link));
    return m;
  }

  /** Local development only (no MAIL_HOST): the link goes to this console. */
  private void printLink(String email, String link, Duration ttl){
    log.warn("""

      ================ PASSWORD RESET LINK (email not configured) ================
      User:    {}
      Link:    {}
      Expires: in {} minutes, works once
      ============================================================================""", email, link, ttl.toMinutes());
  }

  /** j***@gmail.com: enough to tell accounts apart in the log. */
  static String mask(String email){
    int at = email == null ? -1 : email.indexOf('@');
    return at < 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
  }
}
