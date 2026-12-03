import { request, qs } from './client'

/**
 * FR-036 – FR-040: OpenWeatherMap forecast for an outdoor court at a playing date and time (time optional).
 * Always answers with a status: OK | INDOOR | PAST | NOT_YET | NOT_CONFIGURED | UNAVAILABLE (+ message).
 * GET /api/courts/{courtId}/weather?date=YYYY-MM-DD&time=HH:mm
 */
export const getCourtWeather = (courtId, { date, time } = {}) =>
  request(`/courts/${courtId}/weather` + qs({ date, time: time ? time.slice(0, 5) : '' }))
