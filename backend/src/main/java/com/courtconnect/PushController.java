package com.courtconnect;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** FR-055: register this browser for push notifications (any signed-in user). */
@RestController @RequestMapping("/api/push")
public class PushController {
  private final PushService push;
  public PushController(PushService push){ this.push = push; }

  public record TokenRequest(
    @NotBlank(message="That isn't a valid push token.") @Size(min=20, max=512, message="That isn't a valid push token.") String token,
    @Size(max=120, message="Device name must be 120 characters or fewer.") String device) {}
  /** Unregister never fails on a missing token (signing out must always work); only the size is checked. */
  public record UnregisterRequest(@Size(max=512, message="That isn't a valid push token.") String token) {}

  /** Whether the server can send pushes, and how many of my devices are registered. */
  @GetMapping("/status")
  public Map<String, Object> status(@AuthenticationPrincipal User me){
    return Map.of("server_enabled", push.enabled(), "devices", push.deviceCount(me));
  }

  @PostMapping("/tokens")
  public Map<String, Object> register(@AuthenticationPrincipal User me, @Valid @RequestBody TokenRequest r){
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
  public Map<String, Object> unregister(@AuthenticationPrincipal User me, @Valid @RequestBody UnregisterRequest r){
    push.unregister(me, r.token());
    return Map.of("registered", false);
  }
}
