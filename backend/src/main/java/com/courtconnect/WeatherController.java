package com.courtconnect;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.time.LocalTime;

/** FR-036 – FR-040: forecast for an outdoor court at a playing date and time. Any signed-in user. */
@RestController
public class WeatherController {
  private final WeatherService weather;
  public WeatherController(WeatherService weather){ this.weather = weather; }

  /** GET /api/courts/{courtId}/weather?date=2026-11-30&time=18:00 (time optional). Always 200 with a status. */
  @GetMapping("/api/courts/{courtId}/weather")
  public WeatherService.WeatherDto forCourt(@PathVariable Long courtId,
      @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.TIME) LocalTime time){
    return weather.forCourt(courtId, date, time);
  }
}
