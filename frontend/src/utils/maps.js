// Map helpers (FR-029 – FR-035). OpenStreetMap for the map itself; directions open in Google Maps (no key needed).

/** Default centre and distance origin when the player's location isn't shared (FR-033). */
export const CEBU_CITY = { latitude: 10.3157, longitude: 123.8854 }

/** FR-033: straight-line (haversine) distance in km between two { latitude, longitude } points, one decimal. */
export function distanceKm(a, b) {
  const r = (d) => (d * Math.PI) / 180
  const dLat = r(b.latitude - a.latitude), dLng = r(b.longitude - a.longitude)
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(r(a.latitude)) * Math.cos(r(b.latitude)) * Math.sin(dLng / 2) ** 2
  return Math.round(2 * 6371 * Math.asin(Math.sqrt(h)) * 10) / 10
}

/** FR-034: Google Maps directions to a facility, opened in a new tab (uses the player's own location there). */
export const directionsUrl = ({ latitude, longitude }) =>
  `https://www.google.com/maps/dir/?api=1&destination=${latitude},${longitude}`

/** Google Maps search for a place typed as text (e.g. an open game's "Other location"). */
export const placeSearchUrl = (text) =>
  `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(text)}`

/**
 * Directions for an open game. A game posted at a listed court stores "Facility · Court" as its location: that
 * facility's map position is used. A typed location is searched in Google Maps as written.
 * courts: the list from searchCourts (may be empty if it couldn't load).
 */
export function gameDirectionsUrl(location, courts = []) {
  const c = courts.find((x) => `${x.facility.name} · ${x.court_name}` === location)
  return c && c.facility.latitude != null ? directionsUrl(c.facility) : placeSearchUrl(location)
}
