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

/** Directions to an open game: its court's facility when it has one, otherwise Google Maps searches the typed location. */
export const gameDirectionsUrl = (g) => (g.place
  ? directionsUrl(g.place)
  : `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(g.location)}`)
