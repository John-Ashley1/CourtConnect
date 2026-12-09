package com.courtconnect;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Date;
@Service
public class JwtService {
  private static final Logger log = LoggerFactory.getLogger(JwtService.class);
  private final SecretKey key; private final long ttl;
  public JwtService(@Value("${jwt.secret:}") String secret, @Value("${jwt.expiration-ms}") long ttl){
    this.key = keyFor(secret); this.ttl = ttl; }

  /**
   * HS256 needs at least 32 bytes. There is no default secret in the repository (anyone could forge tokens with it):
   * if JWT_SECRET is missing or shorter than 32 characters, the server makes a random secret for this run. It still
   * starts, but everyone has to sign in again after each restart.
   */
  static SecretKey keyFor(String secret){
    byte[] bytes = secret == null ? new byte[0] : secret.trim().getBytes(StandardCharsets.UTF_8);
    if (bytes.length >= 32) return Keys.hmacShaKeyFor(bytes);
    log.warn("JWT_SECRET is missing or shorter than 32 characters. Using a random secret for this run; "
      + "sessions end when the server restarts. Set JWT_SECRET in backend/.env.");
    byte[] random = new byte[64]; new SecureRandom().nextBytes(random);
    return Keys.hmacShaKeyFor(random);
  }

  /**
   * Subject = user id (not email), so changing the email in the profile doesn't sign the user out.
   * "ver" = the user's token version; raising it invalidates every older token (password change/reset).
   */
  public String generate(User u){
    return Jwts.builder().subject(String.valueOf(u.getId()))
      .claim("role", u.getRole().name()).claim("ver", u.getTokenVersion())
      .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis()+ttl)).signWith(key).compact(); }

  /** Verifies signature and expiry; throws JwtException if invalid. */
  public Claims parse(String token){ return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload(); }
}
