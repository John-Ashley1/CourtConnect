package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** GET /api/courts/{id}/weather: signed-in users only, validated input, statuses instead of errors (no key in tests). */
@SpringBootTest @AutoConfigureMockMvc
class WeatherApiTest {
  @MockBean Geocoder geocoder;
  @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired UserRepository users; @Autowired PasswordEncoder encoder; @Autowired JwtService jwt;

  @Test void weatherEndpoint() throws Exception {
    when(geocoder.locate(anyString(), anyString())).thenReturn(new Geocoder.Position(10.33, 123.9));
    String n = UUID.randomUUID().toString().substring(0, 6);
    String admin = jwt.generate(user("wa-" + n, Role.FACILITY_ADMIN)), player = jwt.generate(user("wp-" + n, Role.PLAYER));
    long fac = create("/api/facilities", admin, Map.of("name", "Sky Hub " + n, "phone", "09170000001", "address", "1 Sky St", "city", "Cebu City")).get("facility_id").asLong();
    long out = create("/api/facilities/" + fac + "/courts", admin, Map.of("court_name", "Open Court", "sport_type", "Basketball", "is_indoor", false, "rental_rate", 300)).get("court_id").asLong();
    long in = create("/api/facilities/" + fac + "/courts", admin, Map.of("court_name", "Hall", "sport_type", "Badminton", "is_indoor", true, "rental_rate", 200)).get("court_id").asLong();
    String tomorrow = LocalDate.now(ZoneId.of("Asia/Manila")).plusDays(1).toString();

    mvc.perform(get("/api/courts/" + out + "/weather?date=" + tomorrow)).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/courts/" + out + "/weather?date=" + tomorrow + "&time=18:00:00").header("Authorization", "Bearer " + player))
      .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NOT_CONFIGURED"))
      .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("isn't available right now"))).andExpect(jsonPath("$.time").value("18:00"));
    mvc.perform(get("/api/courts/" + in + "/weather?date=" + tomorrow).header("Authorization", "Bearer " + player))
      .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INDOOR"));
    mvc.perform(get("/api/courts/" + out + "/weather?date=tomorrow").header("Authorization", "Bearer " + player)).andExpect(status().isBadRequest());
    mvc.perform(get("/api/courts/" + out + "/weather?time=25:99").header("Authorization", "Bearer " + player)).andExpect(status().isBadRequest());
    mvc.perform(get("/api/courts/999999/weather").header("Authorization", "Bearer " + player)).andExpect(status().isNotFound());
    // Facility admins can see it too (e.g. their own courts)
    mvc.perform(get("/api/courts/" + out + "/weather").header("Authorization", "Bearer " + admin)).andExpect(status().isOk());
  }

  private User user(String name, Role role){
    User u = new User(); u.setFullName("User " + name); u.setEmail(name + "@test.local");
    u.setPasswordHash(encoder.encode("Password1")); u.setRole(role); return users.save(u);
  }
  private JsonNode create(String url, String token, Object body) throws Exception {
    return json.readTree(mvc.perform(post(url).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
      .content(json.writeValueAsString(body))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }
}
