import { Component, Suspense, lazy } from 'react'

// Leaflet (≈40 kB gzipped + CSS) loads only on pages that show a map.
const LeafletMap = lazy(() => import('./LeafletMap'))

/**
 * Map of facilities on OpenStreetMap (FR-029, FR-030, FR-033). Same props as LeafletMap:
 *   markers: [{ id, label, latitude, longitude, approximate, popup }], selectedId, highlightId, onSelect,
 *   userLocation, interactive, height (px or CSS; null = sized by className), className, label.
 * While loading it shows a placeholder of the same size; if the map code can't load (offline), it says so and the
 * rest of the page keeps working.
 */
export default function MapView(props) {
  const box = { className: 'mapbox map-msg ' + (props.className ?? ''), style: props.height == null ? undefined : { height: props.height } }
  return (
    <MapErrorBoundary fallback={<div {...box} role="status"><p className="map-unavailable">Map unavailable right now.</p></div>}>
      <Suspense fallback={<div {...box} role="status"><span className="muted small">Loading map…</span></div>}>
        <LeafletMap {...props} />
      </Suspense>
    </MapErrorBoundary>
  )
}

class MapErrorBoundary extends Component {
  state = { failed: false }
  static getDerivedStateFromError() { return { failed: true } }
  render() { return this.state.failed ? this.props.fallback : this.props.children }
}
