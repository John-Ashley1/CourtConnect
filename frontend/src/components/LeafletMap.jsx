import { useEffect, useMemo, useRef, useState } from 'react'
import { CircleMarker, MapContainer, Marker, Popup, TileLayer, Tooltip, useMap } from 'react-leaflet'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import iconUrl from 'leaflet/dist/images/marker-icon.png'
import iconRetinaUrl from 'leaflet/dist/images/marker-icon-2x.png'
import shadowUrl from 'leaflet/dist/images/marker-shadow.png'
import { CEBU_CITY } from '../utils/maps'

// Vite renames Leaflet's marker images, so Leaflet can't find them by its own path: point it at the imported files.
delete L.Icon.Default.prototype._getIconUrl
L.Icon.Default.mergeOptions({ iconUrl, iconRetinaUrl, shadowUrl })

const pin = (className) => new L.Icon({ ...L.Icon.Default.prototype.options, iconUrl, iconRetinaUrl, shadowUrl, className })
const ICONS = {
  exact: pin('cc-pin'), exactOn: pin('cc-pin cc-pin-on'),
  approx: pin('cc-pin cc-pin-approx'), approxOn: pin('cc-pin cc-pin-approx cc-pin-on'),
}

const TILE_URL = 'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png'
const ATTRIBUTION = '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'

/**
 * OpenStreetMap map with Leaflet (FR-029, FR-030): one marker per facility, fitted to show them all (Cebu City when
 * there are none), optional popups, a blue dot for the player's location (FR-033), and a highlighted marker that
 * follows the list. Approximate locations (geocoded = false) use an orange marker with the tooltip "Approximate location".
 *   markers: [{ id, label, latitude, longitude, approximate, popup }]
 *   selectedId / highlightId · onSelect(id) · userLocation { latitude, longitude } · interactive (false = small static map)
 * If the tiles can't be loaded, a small "Map unavailable right now" note is shown; pages keep working without the map.
 */
export default function LeafletMap({ markers = [], selectedId, highlightId, onSelect, userLocation, interactive = true,
  height, className = '', label = 'Map of facilities' }) {
  const [tiles, setTiles] = useState({ loaded: false, errors: 0 })
  const offline = typeof navigator !== 'undefined' && navigator.onLine === false
  const unavailable = offline || (!tiles.loaded && tiles.errors >= 4)
  const refs = useRef({})

  const center = markers[0] ? [markers[0].latitude, markers[0].longitude] : [CEBU_CITY.latitude, CEBU_CITY.longitude]
  const still = interactive ? {} : { dragging: false, zoomControl: false, scrollWheelZoom: false, doubleClickZoom: false, touchZoom: false, boxZoom: false, keyboard: false }

  return (
    <div className={'mapbox lmap ' + className} style={height == null ? undefined : { height }} role="region" aria-label={label}>
      <MapContainer center={center} zoom={markers.length === 1 ? 15 : 12} style={{ height: '100%', width: '100%' }}
        scrollWheelZoom={false} attributionControl {...still}>
        <TileLayer url={TILE_URL} attribution={ATTRIBUTION} maxZoom={19}
          eventHandlers={{
            tileload: () => setTiles((t) => (t.loaded ? t : { ...t, loaded: true })),
            tileerror: () => setTiles((t) => ({ ...t, errors: t.errors + 1 })),
          }} />
        <Fit markers={markers} userLocation={userLocation} />
        <Follow id={highlightId ?? selectedId} markers={markers} refs={refs} open={selectedId != null && highlightId == null} />
        <Resize />
        {userLocation && (
          <CircleMarker center={[userLocation.latitude, userLocation.longitude]} radius={8}
            pathOptions={{ color: '#fff', weight: 3, fillColor: '#2563EB', fillOpacity: 1 }}>
            <Tooltip>You are here (approximate)</Tooltip>
          </CircleMarker>
        )}
        {markers.map((m) => {
          const on = m.id === highlightId || m.id === selectedId
          return (
            <Marker key={m.id} position={[m.latitude, m.longitude]} keyboard={interactive}
              icon={m.approximate ? (on ? ICONS.approxOn : ICONS.approx) : (on ? ICONS.exactOn : ICONS.exact)}
              title={m.approximate ? `${m.label} (approximate location)` : m.label} alt={m.label}
              zIndexOffset={on ? 1000 : 0} ref={(r) => { if (r) refs.current[m.id] = r; else delete refs.current[m.id] }}
              eventHandlers={{ click: () => onSelect?.(m.id) }}>
              {m.approximate && <Tooltip direction="top" offset={[0, -36]}>Approximate location</Tooltip>}
              {m.popup && <Popup maxWidth={300} minWidth={220} autoPanPadding={[24, 24]} autoPanPaddingTopLeft={[56, 24]}>{m.popup}</Popup>}
            </Marker>
          )
        })}
      </MapContainer>
      {unavailable && (
        <p className="map-unavailable" role="status">Map unavailable right now. {interactive ? 'The court list still works.' : ''}</p>
      )}
    </div>
  )
}

/** Fits the view to every marker (and the player's dot) whenever that set changes. */
function Fit({ markers, userLocation }) {
  const map = useMap()
  const key = useMemo(() => markers.map((m) => `${m.id}:${m.latitude},${m.longitude}`).join('|')
    + (userLocation ? `|me:${userLocation.latitude},${userLocation.longitude}` : ''), [markers, userLocation])
  useEffect(() => {
    const pts = markers.map((m) => [m.latitude, m.longitude])
    if (userLocation) pts.push([userLocation.latitude, userLocation.longitude])
    if (!pts.length) map.setView([CEBU_CITY.latitude, CEBU_CITY.longitude], 12)
    else if (pts.length === 1) map.setView(pts[0], 15)
    else map.fitBounds(pts, { padding: [36, 36], maxZoom: 15 })
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

/** Brings the highlighted/selected marker into view; opens its popup when it was selected (e.g. from the list). */
function Follow({ id, markers, refs, open }) {
  const map = useMap()
  useEffect(() => {
    const m = markers.find((x) => x.id === id)
    if (!m) return
    const ll = L.latLng(m.latitude, m.longitude)
    if (!map.getBounds().pad(-0.1).contains(ll)) map.panTo(ll)
    if (open) refs.current[id]?.openPopup()
  }, [id, open]) // eslint-disable-line react-hooks/exhaustive-deps
  return null
}

/** Leaflet measures its box once; tell it when the box changes size (sticky panel, phone layout). */
function Resize() {
  const map = useMap()
  useEffect(() => {
    const el = map.getContainer()
    const ro = new ResizeObserver(() => map.invalidateSize())
    ro.observe(el)
    return () => ro.disconnect()
  }, [map])
  return null
}
