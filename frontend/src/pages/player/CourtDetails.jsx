import { useEffect, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { getCourt, listCourtsByFacility } from '../../services/courtService'
import { listSlots } from '../../services/slotService'
import { holdSlots } from '../../services/bookingService'
import { addDays, areaOf, fmtDate, fmtTime, fmtTimeRange, isoDate, parseDate, peso } from '../../utils/format'
import { CEBU_CITY, directionsUrl, distanceKm } from '../../utils/maps'
import { sportIcon } from '../../utils/sports'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import Badge from '../../components/Badge'
import Button from '../../components/Button'
import Card from '../../components/Card'
import EmptyState from '../../components/EmptyState'
import Icon from '../../components/Icon'
import Modal, { ConfirmDialog } from '../../components/Modal'
import MapView from '../../components/MapView'
import { SkeletonPage } from '../../components/Skeleton'
import SlotGrid, { SlotLegend } from '../../components/SlotGrid'
import Tabs, { TabPanel } from '../../components/Tabs'
import { useToast } from '../../components/Toast'
import WeatherCard from '../../components/WeatherCard'

const DAYS = 7
const MAX_HOURS = 4

const slotLength = (m) => (m % 60 === 0 ? `${m / 60} hour${m === 60 ? '' : 's'}` : `${m} minutes`)

/**
 * player-court-details: one court of a facility (other courts as tabs) – header with rate and directions, photo
 * gallery, info cards, date picker and slot grid on the left; a sticky column with the booking summary, weather and
 * location on the right (desktop). On tablets and phones everything stacks and a bottom bar keeps the fee and
 * "Continue" in reach once slots are picked.
 */
export default function CourtDetails() {
  const { courtId } = useParams()
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const toast = useToast()
  const today = isoDate()
  const date = params.get('date') && params.get('date') >= today ? params.get('date') : today
  const [sel, setSel] = useState([])
  const [msg, setMsg] = useState('')
  const [busy, setBusy] = useState(false)
  const [confirming, setConfirming] = useState(false)

  const courtQ = useAsync(() => getCourt(courtId).then((court) =>
    listCourtsByFacility(court.facility_id).then((courts) => ({ court, courts }))), [courtId])
  const slotsQ = useAsync(() => listSlots(courtId, date), [courtId, date])

  useEffect(() => { setSel([]); setMsg('') }, [courtId, date])

  const facility = courtQ.data?.court.facility
  const court = courtQ.data?.court
  // Hours on the selected date (operating_hours: day_of_week 0 = Sunday).
  const dayHours = court?.operating_hours?.find((h) => h.day_of_week === parseDate(date).getDay())

  const pickCourt = (id) => navigate(`/player/courts/${id}?date=${date}`, { replace: true })
  const pickDate = (d) => { const p = new URLSearchParams(params); p.set('date', d); setParams(p, { replace: true }) }

  // Times earlier today can't be booked.
  const nowTime = new Date().toTimeString().slice(0, 8)
  const allSlots = slotsQ.data ?? []
  const slots = date === today ? allSlots.filter((s) => s.start_time > nowTime) : allSlots
  const hiddenPast = allSlots.length - slots.length

  const toggle = (slot) => {
    setMsg('')
    const at = (id) => slots.findIndex((s) => s.slot_id === id)
    const i = at(slot.slot_id)
    if (sel.includes(slot.slot_id)) {
      if (slot.slot_id === sel[0]) setSel(sel.slice(1))
      else if (slot.slot_id === sel[sel.length - 1]) setSel(sel.slice(0, -1))
      else setSel([slot.slot_id])
      return
    }
    if (!sel.length) { setSel([slot.slot_id]); return }
    const first = at(sel[0]), last = at(sel[sel.length - 1])
    const extendsAfter = i === last + 1 && slots[last].end_time === slot.start_time
    const extendsBefore = i === first - 1 && slot.end_time === slots[first].start_time
    if (!extendsAfter && !extendsBefore) { setSel([slot.slot_id]); return }
    if (sel.length >= MAX_HOURS) { setMsg(`You can book up to ${MAX_HOURS} slots at a time.`); return }
    setSel(extendsAfter ? [...sel, slot.slot_id] : [slot.slot_id, ...sel])
  }

  const picked = slots.filter((s) => sel.includes(s.slot_id))
  const hours = court ? picked.length * (court.slot_minutes / 60) : 0
  const fee = court ? court.rental_rate * hours : 0
  const time = picked.length ? fmtTimeRange(picked[0].start_time, picked[picked.length - 1].end_time) : ''

  const book = async () => {
    setBusy(true)
    setConfirming(false)
    try {
      const b = await holdSlots({ courtId: court.court_id, slotIds: sel })
      navigate(`/player/checkout/${b.booking_id}`)
    } catch (ex) {
      setBusy(false)
      setMsg(ex.message)
      if (ex.status === 409) { setSel([]); slotsQ.reload() }
      else toast(ex.message, 'err')
    }
  }

  const toSlots = () => {
    const el = document.getElementById('slot-picker')
    el?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    el?.querySelector('.date-chip.on, .date-chip')?.focus({ preventScroll: true })
  }

  const ready = courtQ.status === 'ready'
  const km = ready ? distanceKm(CEBU_CITY, facility) : null

  return (
    <AppLayout className={'cd-page' + (picked.length ? ' cd-has-bar' : '')}
      title={ready ? court.court_name : 'Court details'}
      titleAside={ready && <span className="cd-badges">
        <Badge tone="info"><Icon name={sportIcon(court.sport_type)} size={14} />{court.sport_type}</Badge>
        <Badge tone="mute">{court.is_indoor ? 'Indoor' : 'Outdoor'}</Badge>
      </span>}
      description={ready && <span className="cd-meta">
        <b>{facility.name}</b><span aria-hidden="true"> · </span>{areaOf(facility.address)}
        <span aria-hidden="true"> · </span>{km} km from Cebu City{facility.geocoded === false && ' (approximate)'}
      </span>}
      actions={ready && <div className="cd-head-actions">
        <p className="cd-rate"><b>{peso(court.rental_rate)}</b><span> / hour</span></p>
        <div className="row-wrap">
          <Button variant="sec" icon="map" href={directionsUrl(facility)}>Get directions</Button>
          <Button className="only-narrow" icon="calendar" onClick={toSlots}>Book a slot</Button>
        </div>
      </div>}>
      <AsyncContent state={courtQ} loading={<SkeletonPage kind="cards" />} errorTitle="Can’t load this court">
        {({ courts }) => (
          <div className="cd-layout">
            <div className="cd-main">
              {courts.length > 1 && (
                <Tabs idPrefix="court" label={`Courts at ${facility.name}`} value={court.court_id} onChange={pickCourt}
                  tabs={courts.map((c) => ({ id: c.court_id, label: c.court_name }))} />
              )}
              <CourtPanel tabs={courts.length > 1} value={court.court_id}>
                <Gallery court={court} />
                <ul className="plain cd-facts" aria-label="Court information">
                  <Fact icon={sportIcon(court.sport_type)} label="Sport" value={court.sport_type} />
                  <Fact icon={court.is_indoor ? 'building' : 'cloud'} label="Type" value={court.is_indoor ? 'Indoor' : 'Outdoor'} />
                  <Fact icon="tag" label="Rate" value={`${peso(court.rental_rate)} / hour`} />
                  <Fact className="cd-fact-hours" icon="clock" label={`Hours on ${parseDate(date).toLocaleDateString('en-PH', { weekday: 'short' })}`}
                    value={dayHours?.is_open ? `${fmtTime(dayHours.open_time)} – ${fmtTime(dayHours.close_time)}` : 'Closed'} />
                  <Fact className="cd-fact-slot" icon="timer" label="Slot length" value={slotLength(court.slot_minutes)} />
                </ul>
              </CourtPanel>

              <Card id="slot-picker" className="cd-slots" title="Choose a time slot" subtitle={`Pick 1 to ${MAX_HOURS} slots in a row.`} actions={<SlotLegend />}>
                <div className="date-chips" role="group" aria-label="Date">
                  {Array.from({ length: DAYS }, (_, i) => addDays(today, i)).map((d) => {
                    const on = d === date
                    const dt = parseDate(d)
                    return (
                      <button key={d} type="button" className={'chip date-chip' + (on ? ' on' : '')} aria-pressed={on}
                        aria-label={fmtDate(d)} onClick={() => pickDate(d)}>
                        <span className="xsmall">{dt.toLocaleDateString('en-PH', { weekday: 'short' })}</span>
                        <span>{dt.toLocaleDateString('en-PH', { month: 'short', day: 'numeric' })}</span>
                      </button>
                    )
                  })}
                </div>
                <div className="mt-12">
                  <AsyncContent state={slotsQ} loading={<SkeletonPage rows={2} />} errorTitle="Can’t load time slots"
                    reassurance="Nothing has been booked."
                    isEmpty={() => slots.length === 0}
                    empty={<EmptyState compact icon="clock" title={hiddenPast ? 'No more slots today' : 'No slots on this date'}>
                      {hiddenPast ? 'All of today’s times have passed. Pick another date.' : 'This court has no time slots on this date. Pick another date.'}
                    </EmptyState>}>
                    {() => <>
                      <SlotGrid slots={slots} selected={sel} onToggle={toggle} label={`Time slots for ${fmtDate(date)}`} />
                      {hiddenPast > 0 && <p className="hint">Earlier times today have already passed.</p>}
                    </>}
                  </AsyncContent>
                  {msg && <p className="ferr" role="alert">{msg}</p>}
                </div>
              </Card>
            </div>

            <aside className="cd-side" aria-label="Booking, weather and location">
              <Card title="Booking summary" aria-live="polite">
                {!picked.length ? (
                  <p className="muted small mt-8">Pick an <b>Available</b> slot to see the booking fee.</p>
                ) : <>
                  <dl className="sum">
                    <div><dt>Court</dt><dd>{court.court_name}</dd></div>
                    <div><dt>Date</dt><dd>{fmtDate(date)}</dd></div>
                    <div><dt>Time</dt><dd>{time}</dd></div>
                    <div><dt>Rate × hours</dt><dd className="normal">{peso(court.rental_rate)} × {hours} hr</dd></div>
                    <div className="sum-total"><dt>Booking fee</dt><dd>{peso(fee)}</dd></div>
                  </dl>
                  <Button block className="mt-16" busy={busy} onClick={() => setConfirming(true)}>Book {time}</Button>
                  <p className="hint">Booking holds the slot as <b>Pending</b> for {court.payment_hold_minutes} minutes until it’s paid or confirmed. Holds that aren’t confirmed in time are released automatically.</p>
                </>}
              </Card>

              <Card title="Weather forecast" subtitle={court.is_indoor ? undefined : picked.length ? `${fmtDate(date)} · ${fmtTime(picked[0].start_time)}` : `${fmtDate(date)} · pick a time for its forecast`}>
                <div className="mt-12">
                  <WeatherCard courtId={court.court_id} date={date} time={picked[0]?.start_time} indoor={court.is_indoor} />
                </div>
              </Card>

              <Card title="Location">
                <div className="mt-12">
                  <MapView height={180} interactive={false} label={`Map showing ${facility.name}`}
                    markers={[{ id: facility.facility_id, label: facility.name, latitude: facility.latitude, longitude: facility.longitude, approximate: facility.geocoded === false }]} />
                </div>
                <p className="small mt-12"><b>{facility.name}</b></p>
                <p className="muted small">{facility.address}</p>
                {facility.geocoded === false && <p className="xsmall approx-tag mt-4">Approximate location on the map. Check the address with the facility.</p>}
                <Button variant="sec" block icon="map" className="mt-12" href={directionsUrl(facility)}>Get directions</Button>
              </Card>
            </aside>
          </div>
        )}
      </AsyncContent>

      {court && picked.length > 0 && (
        <div className="cd-bar only-narrow" role="region" aria-label="Your selection">
          <div className="min0">
            <b className="cd-bar-fee">{peso(fee)}</b>
            <p className="xsmall muted">{fmtDate(date)} · {time} · {hours} hr</p>
          </div>
          <Button busy={busy} onClick={() => setConfirming(true)}>Continue</Button>
        </div>
      )}

      {court && picked.length > 0 && (
        <ConfirmDialog open={confirming} busy={busy} title={`Book ${court.court_name}?`} confirmLabel={`Book for ${peso(fee)}`} cancelLabel="Go back"
          onCancel={() => setConfirming(false)} onConfirm={book}>
          {`${facility.name}
${fmtDate(date)} · ${time}

`
            + `Booking fee: ${peso(court.rental_rate)} × ${hours} hr = ${peso(fee)}

`
            + `The slot is held as Pending for ${court.payment_hold_minutes} minutes. If the booking isn’t paid or confirmed by then, it is released automatically.`}
        </ConfirmDialog>
      )}
    </AppLayout>
  )
}

/** The court's photo and facts: a tab panel when the facility has several courts, otherwise a plain block. */
function CourtPanel({ tabs, value, children }) {
  return tabs ? <TabPanel idPrefix="court" value={value} className="cd-stack">{children}</TabPanel> : <div className="cd-stack">{children}</div>
}

function Fact({ icon, label, value, className = '' }) {
  return (
    <li className={'cd-fact ' + className}>
      <span className="cd-fact-icon" aria-hidden="true"><Icon name={icon} size={18} /></span>
      <span className="min0"><span className="cd-fact-label">{label}</span><b className="cd-fact-value">{value}</b></span>
    </li>
  )
}

/**
 * Photo gallery: a 16:9 hero (never the photo's natural size) plus up to 3 thumbnails when there are more photos;
 * a thumbnail swaps the main image, and the main image opens a lightbox (Esc closes). No photo, or a photo that
 * can't load: a placeholder of the same size with the sport icon.
 */
function Gallery({ court }) {
  const photos = (court.photo_urls?.length ? court.photo_urls : [court.photo_url]).filter(Boolean)
  const [current, setCurrent] = useState(0)
  const [failed, setFailed] = useState({})
  const [open, setOpen] = useState(false)
  useEffect(() => { setCurrent(0); setFailed({}) }, [court.court_id])
  const src = photos[current]

  if (!src || failed[src]) {
    return (
      <div className="cd-hero cd-hero-ph" role="img" aria-label={`No photo of ${court.court_name} yet`}>
        <span className="cd-hero-ph-icon"><Icon name={sportIcon(court.sport_type)} size={44} /></span>
        <span><b>{court.sport_type}</b> · {court.is_indoor ? 'Indoor' : 'Outdoor'} court</span>
        <span className="xsmall muted">No photo yet</span>
      </div>
    )
  }
  const others = photos.map((p, i) => ({ p, i })).filter((x) => x.i !== current && !failed[x.p]).slice(0, 3)
  return (
    <div className={'cd-gallery' + (others.length ? ' has-thumbs' : '')}>
      <button type="button" className="cd-hero" onClick={() => setOpen(true)} aria-label={`Open the photo of ${court.court_name} larger`}>
        <img src={src} alt={`Photo of ${court.court_name}`} onError={() => setFailed((f) => ({ ...f, [src]: true }))} />
        <span className="cd-hero-zoom" aria-hidden="true"><Icon name="expand" size={16} /></span>
      </button>
      {others.length > 0 && (
        <ul className="plain cd-thumbs" aria-label="More photos">
          {others.map(({ p, i }) => (
            <li key={p}>
              <button type="button" className="cd-thumb" onClick={() => { setCurrent(i); setOpen(true) }} aria-label={`Show photo ${i + 1} of ${photos.length}`}>
                <img src={p} alt="" onError={() => setFailed((f) => ({ ...f, [p]: true }))} />
              </button>
            </li>
          ))}
        </ul>
      )}
      <Modal open={open} wide title={`${court.court_name} · photo ${current + 1} of ${photos.length}`} onClose={() => setOpen(false)}>
        <img className="cd-lightbox" src={src} alt={`Photo of ${court.court_name}`} />
      </Modal>
    </div>
  )
}
