package com.courtconnect;
import com.courtconnect.Dtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController @RequestMapping("/api/auth")
public class AuthController {
  private final UserRepository users; private final PasswordEncoder encoder; private final JwtService jwt; private final PasswordResetService resets;
  public AuthController(UserRepository users, PasswordEncoder encoder, JwtService jwt, PasswordResetService resets){
    this.users=users; this.encoder=encoder; this.jwt=jwt; this.resets=resets; }
  @PostMapping("/register")
  public AuthResponse register(@Valid @RequestBody RegisterRequest r){
    String email = r.email().trim().toLowerCase();
    if (r.fullName().trim().length() < 2) throw new ApiException(HttpStatus.BAD_REQUEST, "fullName", "Full name must be 2 to 100 characters.");
    if (users.existsByEmail(email)) throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
    User u = new User(); u.setFullName(r.fullName().trim()); u.setEmail(email);
    u.setPasswordHash(encoder.encode(r.password())); u.setRole(Role.PLAYER);   // self-registration creates players only
    users.save(u); return new AuthResponse(jwt.generate(u), UserDto.of(u));
  }
  @PostMapping("/login")
  public AuthResponse login(@Valid @RequestBody LoginRequest r){
    User u = users.findByEmail(r.email().trim().toLowerCase()).filter(x -> encoder.matches(r.password(), x.getPasswordHash()))
      .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Incorrect email or password."));
    // Checked after the password, so the answer doesn't reveal which emails are registered.
    if (!u.isActive()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account has been deactivated. Contact the CourtConnect administrator.");
    return new AuthResponse(jwt.generate(u), UserDto.of(u));
  }
  @GetMapping("/me") public UserDto me(@AuthenticationPrincipal User u){ return UserDto.of(u); }

  /** Same answer whether or not the email is registered. */
  @PostMapping("/forgot-password")
  public MessageResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest r){
    resets.requestReset(r.email());
    return new MessageResponse("If an account exists for that email, we've sent a link to reset your password. It expires in "
      + PasswordResetService.TTL.toMinutes() + " minutes.");
  }

  @PostMapping("/reset-password")
  public ResetPasswordResponse resetPassword(@Valid @RequestBody ResetPasswordRequest r){
    Role role = resets.resetPassword(r.token(), r.newPassword());
    return new ResetPasswordResponse("Your password has been reset. Sign in with your new password.", role);
  }
}
