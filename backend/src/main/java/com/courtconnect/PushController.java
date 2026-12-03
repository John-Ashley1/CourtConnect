package com.courtconnect;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** FR-055: register this browser for push notifications (any signed-in user). */
@RestController @RequestMapping("/api/push")
public class PushController {
  private final PushService push;
  public PushController(PushService push){ this.push = push; }

  public record TokenRequest(String token, String device) {}

  /** Whether the server can send pushes, and how many of my devices are registered. */
  @GetMapping("/status")
  public Map<String, Object> status(@AuthenticationPrincipal User me){
    return Map.of("server_enabled", push.enabled(), "devices", push.deviceCount(me));
  }

  @PostMapping("/tokens")
  public Map<String, Object> register(@AuthenticationPrincipal User me, @RequestBody TokenRequest r){
    push.register(me, r.token(), r.device());
    return Map.of("registered", true, "server_enabled", push.enabled());
  }

  /** Sends a test push to my registered devices (not saved as a notification). */
  @PostMapping("/test")
  public Map<String, Object> test(@AuthenticationPrincipal User me){
    if (!push.enabled() || push.deviceCount(me) == 0)
      throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, push.enabled()
        ? "Turn on push notifications on this device first." : "Push notifications aren't available right now.");
    push.push(me, "CourtConnect", "Push notifications are working on this device.", "/", "test");
    return Map.of("sent", true);
  }

  /** POST (not DELETE with a body) so the token never appears in a URL or access log. */
  @PostMapping("/tokens/unregister")
  public Map<String, Object> unregister(@AuthenticationPrincipal User me, @RequestBody TokenRequest r){
    push.unregister(me, r.token());
    return Map.of("registered", false);
  }
}
