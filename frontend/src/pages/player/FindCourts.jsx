import { useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { SPORTS } from '../../constants/status'
import { useAsync } from '../../hooks/useAsync'
import { DEFAULT_ORIGIN, searchCourts } from '../../services/courtService'
import { addDays, areaOf, fmtDate, isoDate, peso } from '../../utils/format'
import { directionsUrl } from '../../utils/maps'
import { sportIcon } from '../../utils/sports'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import Badge from '../../components/Badge'
import Button from '../../components/Button'
import Card from '../../components/Card'
import EmptyState from '../../components/EmptyState'
import Icon from '../../components/Icon'
import MapView from '../../components/MapView'
import { ConfirmDialog } from '../../components/Modal'
import Select from '../../components/Select'
import Skeleton from '../../components/Skeleton'
import { useToast } from '../../components/Toast'

const DAYS = 7
const DISTANCES = [{ value: '', label: 'Any distance' }, { value: '2', label: 'Within 2 km' }, { value: '5', label: 'Within 5 km' }, { value: '10', label: 'Within 10 km' }]


/** 'Nearest first · within 5 km', shown on the right of the results header. */
const sortSummary = (sort, maxKm) =>
  (sort === 'rate' ? 'Lowest rate first' : 'Nearest first') + (maxKm ? ` · within ${maxKm} km` : ' · any distance')

/**
 * player-find-courts (FR-029 – FR-035): filter by sport and date, distance from the player's location (or Cebu City),
 * sort by distance or rate; the list and the OpenStreetMap map show the same results. Hovering or clicking a court
 * highlights its facility's marker; clicking a marker opens its courts. The list stays the main way to browse.
 */
export default function FindCourts() {
  const toast = useToast()
  const [params, setParams] = useSearchParams()
  const today = isoDate()
  const sport = SPORTS.includes(params.get('sport')) ? params.get('sport') : 'All'
  const date = params.get('date') || today
  const maxKm = params.get('km') || ''
  const sort = params.get('sort') === 'rate' ? 'rate' : 'distance'
  const [origin, setOrigin] = useState(DEFAULT_ORIGIN)
  const [locating, setLocating] = useState(false)
  const [askLocation, setAskLocation] = useState(false)
  const [selFac, setSelFac] = useState(null)   // clicked marker or court card
  const [hoverFac, setHoverFac] = useState(null) // court card under the pointer / keyboard focus
  const usingMine = origin !== DEFAULT_ORIGIN

  const set = (k, v) => {
    const p = new URLSearchParams(params)
    if (v && v !== 'All') p.set(k, v); else p.delete(k)
    setParams(p, { replace: true })
  }

  const q = useAsync(() => searchCourts({ sport, date, maxKm: Number(maxKm) || undefined, sort, origin }),
    [sport, date, maxKm, sort, origin.latitude, origin.longitude])

  const dates = Array.from({ length: DAYS }, (_, i) => {
    const d = addDays(today, i)
    return { value: d, label: (i === 0 ? 'Today · ' : '') + fmtDate(d) }
  })

  const useMyLocation = () => {
    setAskLocation(false)
    if (!navigator.geolocation) { toast('This browser can’t share its location.', 'err'); return }
    setLocating(true)
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setLocating(false)
        setOrigin({ latitude: pos.coords.latitude, longitude: pos.coords.longitude, label: 'your current location (approximate)' })
        toast('Location on. Showing distances from where you are.')
      },
      (e) => {
        setLocating(false)
        setOrigin(DEFAULT_ORIGIN)
        toast(e?.code === 1 ? 'Location permission was denied. Distances are measured from Cebu City instead.'
          : 'We couldn’t get your location. Distances are measured from Cebu City instead.', 'err')
      },
      { timeout: 10000, maximumAge: 300000 },
    )
  }

  return (
    <AppLayout title="Find courts" description="Search nearby courts by sport, date and distance, then pick one to see open slots.">
      {!q.notBuilt && (<Card className="filters">
        <div className="row-wrap" role="group" aria-label="Sport">
          <b className="small">Sport</b>
          {['All', ...SPORTS].map((s) => (
            <button key={s} type="button" className={'chip' + (sport === s ? ' on' : '')} aria-pressed={sport === s} onClick={() => set('sport', s)}>{s}</button>
          ))}
        </div>
        <div className="toolbar mb-0">
          <Select id="fc-date" label="Date" options={dates} value={date} onChange={(e) => set('date', e.target.value === today ? '' : e.target.value)} />
          <Select id="fc-dist" label="Distance" options={DISTANCES} value={maxKm} onChange={(e) => set('km', e.target.value)} />
          <Select id="fc-sort" label="Sort by" options={[{ value: 'distance', label: 'Nearest first' }, { value: 'rate', label: 'Lowest rate first' }]}
            value={sort} onChange={(e) => set('sort', e.target.value === 'rate' ? 'rate' : '')} />
          {usingMine
            ? <Button variant="sec" icon="close" onClick={() => setOrigin(DEFAULT_ORIGIN)}>Stop using my location</Button>
            : <Button variant="sec" icon="pin" busy={locating} onClick={() => setAskLocation(true)}>Use my location</Button>}
        </div>
        <p className="hint m-0">
          {usingMine
            ? 'Using your current location (approximate, the blue dot on the map). Distances are straight-line from where you are now.'
            : 'Showing distances from Cebu City. Allow location access to use where you are.'}
        </p>
      </Card>)}

      <div className="fc-layout mt-16">
        <section aria-label="Results" className="fc-list">
          <AsyncContent state={q} loading={<ResultSkeleton />} errorTitle="Can’t load courts"
            isEmpty={(d) => !d.length}
            empty={<EmptyState icon="search" title="No courts match your filters">Try another sport, a later date, or a wider distance.</EmptyState>}>
            {(courts) => <>
              <div className="fc-head">
                <p className="b" aria-live="polite">{courts.length} {courts.length === 1 ? 'court' : 'courts'} found · {fmtDate(date)}</p>
                <p className="muted xsmall">{sortSummary(sort, maxKm)}</p>
              </div>
              {courts.map((c) => (
                <CourtResult key={c.court_id} c={c} date={date} on={c.facility_id === selFac}
                  onHover={setHoverFac} onSelect={setSelFac} />
              ))}
            </>}
          </AsyncContent>
        </section>

        <section aria-label="Map" className="fc-side">
          {q.status === 'ready' && (
            <FacilityMap courts={q.data} selFac={selFac} setSelFac={setSelFac} hoverFac={hoverFac} date={date}
              userLocation={usingMine ? origin : null} />
          )}
        </section>
      </div>

      <ConfirmDialog open={askLocation} title="Use your location?" confirmLabel="Allow location"
        onCancel={() => setAskLocation(false)} onConfirm={useMyLocation}>
        Your browser will ask for permission to share your location. CourtConnect uses it only to measure distances to courts and doesn’t track you.
      </ConfirmDialog>
    </AppLayout>
  )
}

function FacilityMap({ courts, selFac, setSelFac, hoverFac, date, userLocation }) {
  const facilities = useMemo(() => {
    const m = new Map()
    courts.forEach((c) => {
      const f = m.get(c.facility_id) ?? { ...c.facility, km: c.distance_km, courts: [] }
      f.courts.push(c)
      m.set(c.facility_id, f)
    })
    return [...m.values()]
  }, [courts])

  return (
    <MapView height={null} className="fc-map" selectedId={selFac} highlightId={hoverFac} onSelect={setSelFac}
      userLocation={userLocation} label={`Map of ${facilities.length} ${facilities.length === 1 ? 'facility' : 'facilities'} with matching courts`}
      markers={facilities.map((f) => ({
        id: f.facility_id, label: f.name, latitude: f.latitude, longitude: f.longitude, approximate: f.geocoded === false,
        popup: <FacilityPopup f={f} date={date} />,
      }))} />
  )
}

/** FR-030: a facility's matching courts for the selected date, from its marker. */
function FacilityPopup({ f, date }) {
  return (
    <div className="map-pop">
      <b className="map-pop-title">{f.name}</b>
      <p className="muted xsmall">{areaOf(f.address)} · {f.km} km away</p>
      {f.geocoded === false && <p className="map-pop-approx xsmall">Approximate location: check the address with the facility.</p>}
      <ul className="plain map-pop-list">
        {f.courts.map((c) => (
          <li key={c.court_id}>
            <div className="min0">
              <b className="small">{c.court_name}</b>
              <p className="muted xsmall">{c.sport_type} · {c.is_indoor ? 'Indoor' : 'Outdoor'} · {peso(c.rental_rate)}/hr</p>
              <Badge tone={c.open_slots ? 'ok' : 'mute'}>{c.open_slots ? `${c.open_slots} open ${c.open_slots === 1 ? 'slot' : 'slots'}` : 'Fully booked'}</Badge>
            </div>
            <Link className="btn pri sm" to={`/player/courts/${c.court_id}?date=${date}`}>View slots</Link>
          </li>
        ))}
      </ul>
      <a className="map-pop-dir xsmall" href={directionsUrl(f)} target="_blank" rel="noopener noreferrer">Directions in Google Maps<span className="sr-only"> (opens in a new tab)</span></a>
    </div>
  )
}

/**
 * One court: thumbnail (or sport placeholder) · name, setting, facility, distance, sport, rate, availability · actions.
 * The photo and the name both open Court Details. The photo link is skipped by Tab and screen readers (same target as the name).
 */
function CourtResult({ c, date, on, onHover, onSelect }) {
  const to = `/player/courts/${c.court_id}?date=${date}`
  const open = c.open_slots > 0
  return (
    // Hover / keyboard focus highlights the facility's marker; clicking the card (not its links) selects it on the map.
    <article className={'result' + (on ? ' on' : '')}
      onMouseEnter={() => onHover(c.facility_id)} onMouseLeave={() => onHover(null)}
      onFocus={() => onHover(c.facility_id)} onBlur={() => onHover(null)}
      onClick={(e) => { if (!e.target.closest('a, button')) onSelect(c.facility_id) }}>
      <Link to={to} className="result-photo" tabIndex={-1} aria-hidden="true">
        {c.photo_url
          ? <img src={c.photo_url} alt="" loading="lazy" />
          : <span className="result-ph"><Icon name={sportIcon(c.sport_type)} size={34} /><span>{c.sport_type}</span></span>}
      </Link>
      <div className="result-body">
        <div className="result-title">
          <h2><Link to={to}>{c.court_name}</Link></h2>
          <Badge tone="info">{c.is_indoor ? 'Indoor' : 'Outdoor'}</Badge>
        </div>
        <p className="muted small">{c.facility.name} · {c.distance_km} km away{c.facility.geocoded === false && <span className="approx-tag"> · approximate location</span>}</p>
        <p className="result-meta">
          <b>{c.sport_type}</b><span aria-hidden="true">·</span><span>{peso(c.rental_rate)}/hr</span>
          <Badge tone={open ? 'ok' : 'mute'} dot>{open ? `${c.open_slots} ${c.open_slots === 1 ? 'slot' : 'slots'} open` : 'Fully booked'}</Badge>
        </p>
      </div>
      <div className="result-actions">
        <Button variant="sec" size="sm" icon="map" href={directionsUrl(c.facility)} aria-label={`Directions to ${c.facility.name} in Google Maps`}>Directions</Button>
        <Button size="sm" variant={open ? 'pri' : 'sec'} to={to}
          aria-label={`${open ? 'View slots' : 'View schedule'} for ${c.court_name} at ${c.facility.name}`}>
          {open ? 'View slots' : 'View schedule'}
        </Button>
      </div>
    </article>
  )
}

/** Loading placeholders shaped like the result cards. */
function ResultSkeleton() {
  return (
    <div className="fc-list" role="status" aria-busy="true">
      <Skeleton height={20} width={220} radius={6} />
      {Array.from({ length: 4 }, (_, i) => (
        <div className="result result-skel" key={i} aria-hidden="true">
          <div className="result-photo skel" />
          <div className="result-body">
            <Skeleton height={18} width="55%" radius={6} />
            <Skeleton height={14} width="40%" radius={6} />
            <Skeleton height={14} width="65%" radius={6} />
          </div>
          <div className="result-actions"><Skeleton height={36} width={100} radius={10} /><Skeleton height={36} width={110} radius={10} /></div>
        </div>
      ))}
      <span className="sr-only">Loading courts…</span>
    </div>
  )
}
