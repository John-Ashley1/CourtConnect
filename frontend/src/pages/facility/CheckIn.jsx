import { useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { confirmCheckIn, listFacilityBookings, verifyBookingCode } from '../../services/facilityBookingService'
import { fmtBookingWhen, fmtDate, fmtDateTime, fmtTime, isoDate, peso } from '../../utils/format'
import AppLayout from '../../components/AppLayout'
import Badge, { StatusBadge } from '../../components/Badge'
import Button from '../../components/Button'
import Card from '../../components/Card'
import Icon from '../../components/Icon'
import QrScanner from '../../components/QrScanner'
import Skeleton from '../../components/Skeleton'
import { useToast } from '../../components/Toast'

/** Booking codes: CC-YYMM-XXXXXX (6 letters/digits). The server checks the same format. */
const CODE = /^CC-\d{4}-[A-Z0-9]{6}$/

/**
 * facility-check-in (FR-028): scan the player's QR code (or type the code under it), see whether the booking is
 * valid, and confirm the check-in. The server decides: own facilities only, Confirmed only, on the day from
 * 60 minutes before the start until it ends, and only once.
 */
export default function CheckIn() {
  const toast = useToast()
  const [code, setCode] = useState('')
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState(null) // { booking } | { error, offline }
  const todayQ = useAsync(() => listFacilityBookings({ period: 'today', status: 'CONFIRMED', size: 100 }).then((p) => p.items), [])

  const verify = async (raw = code) => {
    const c = raw.trim().toUpperCase()
    setResult(null)
    if (!c) { setErr('Enter the booking code shown under the player’s QR code.'); return }
    if (!CODE.test(c)) { setErr('That isn’t a CourtConnect booking code. Codes look like CC-2611-AB3CD4.'); return }
    setErr('')
    setBusy(true)
    try {
      setResult({ booking: await verifyBookingCode(c) })
    } catch (ex) {
      setResult({ error: ex.offline ? 'We can’t reach the server to verify codes right now. Don’t admit players on an unverified code. Try again.' : ex.message, offline: ex.offline })
    } finally { setBusy(false) }
  }

  const onScan = (text) => { setCode(text.trim().toUpperCase()); verify(text) }

  const checkIn = async () => {
    setBusy(true)
    try {
      const b = await confirmCheckIn(result.booking.booking_id)
      setResult({ booking: b })
      todayQ.setData((rows) => rows?.map((r) => (r.booking_id === b.booking_id ? b : r)))
      toast(`${b.player?.full_name ?? 'Player'} checked in for ${b.qr_code}.`)
    } catch (ex) {
      toast(ex.offline ? 'Can’t reach the server. The player isn’t checked in yet. Try again.' : ex.message, 'err')
      if (!ex.offline) verifyBookingCode(result.booking.qr_code).then((b) => setResult({ booking: b })).catch(() => {})
    } finally { setBusy(false) }
  }

  const b = result?.booking
  const notToday = b && b.slot.slot_date !== isoDate()

  return (
    <AppLayout title="QR check-in" description="Scan the player’s QR code or type the code under it, then confirm their check-in.">
      <div className="split align-start">
        <div className="split-side">
          <Card title="Scan QR code" subtitle="Uses this device’s camera. Nothing is uploaded.">
            <div className="mt-12"><QrScanner onCode={onScan} disabled={busy} /></div>
          </Card>
          <Card title="Today’s confirmed bookings">
            {todayQ.status === 'loading' && <Skeleton height={60} style={{ marginTop: 12 }} />}
            {todayQ.status === 'error' && <p className="muted small mt-8">Can’t load today’s list. Codes can still be verified.</p>}
            {todayQ.status === 'ready' && (!todayQ.data.length
              ? <p className="muted small mt-8">No confirmed bookings at your facilities today.</p>
              : <ul className="plain mt-8">
                  {todayQ.data.map((r) => (
                    <li className="list-row" key={r.booking_id}>
                      <b className="time-col">{fmtTime(r.slot.start_time)}</b>
                      <div className="grow min0"><b className="small">{r.court.court_name}</b><p className="muted xsmall">{r.player?.full_name} · {r.qr_code}</p></div>
                      {r.checked_in_at ? <Badge tone="ok">Checked in</Badge>
                        : <Button variant="link" size="sm" onClick={() => { setCode(r.qr_code); verify(r.qr_code) }} aria-label={`Verify ${r.qr_code}`}>Verify</Button>}
                    </li>
                  ))}
                </ul>)}
          </Card>
        </div>

        <div className="split-main stack">
          <Card as="form" title="Enter booking code" onSubmit={(e) => { e.preventDefault(); verify() }} noValidate>
            <label className="lbl mt-12" htmlFor="ci-code">Booking code</label>
            <div className="row-wrap nowrap-row">
              <input id="ci-code" className={'inp mono' + (err ? ' bad' : '')} placeholder="CC-2611-AB3CD4" autoComplete="off" autoCapitalize="characters"
                spellCheck={false} maxLength={20} value={code} onChange={(e) => { setCode(e.target.value); setErr('') }}
                aria-invalid={!!err} aria-describedby={err ? 'ci-err' : 'ci-hint'} />
              <Button type="submit" busy={busy && !b}>Verify</Button>
            </div>
            {err ? <p className="ferr" id="ci-err" role="alert">{err}</p> : <p className="hint" id="ci-hint">The code is printed under the player’s QR code.</p>}
          </Card>

          {result?.error && <div className="banner bn-err" role="alert"><Icon name={result.offline ? 'offline' : 'alert'} /><span>{result.error}</span>
            {result.offline && <Button variant="sec" size="sm" onClick={() => verify()}>Try again</Button>}</div>}

          {b && b.status !== 'CONFIRMED' && (
            <div className="banner bn-err" role="alert"><Icon name="ban" />
              <span>Booking {b.qr_code} ({b.player?.full_name}) is <b>{b.status === 'PENDING' ? 'not paid or confirmed yet' : b.status.toLowerCase()}</b>. Don’t admit this player for that booking.</span>
            </div>
          )}

          {b && b.status === 'CONFIRMED' && (
            <Card role="status">
              <div className="row-wrap gap-8">
                <span className={'row-icon' + (b.checked_in_at ? ' row-icon-done' : '')} aria-hidden="true"><Icon name="check" size={24} /></span>
                <div>
                  <b className="md">{b.checked_in_at ? 'Already checked in' : 'Valid booking'}</b>
                  <p className="muted small">{b.payment?.status === 'PAID' ? `Paid online${b.payment.method && b.payment.method !== 'Xendit' ? ` with ${b.payment.method}` : ''}` : 'Confirmed by your facility'}</p>
                </div>
              </div>
              <dl className="facts-grid">
                <div><dt>Player</dt><dd>{b.player?.full_name}</dd></div>
                <div><dt>Code</dt><dd>{b.qr_code}</dd></div>
                <div><dt>Court</dt><dd>{b.court.court_name} · {b.facility.name}</dd></div>
                <div><dt>Time</dt><dd>{fmtBookingWhen(b)}</dd></div>
                <div><dt>Fee</dt><dd>{peso(b.total_fee)}</dd></div>
                <div><dt>Booking</dt><dd><StatusBadge kind="booking" status={b.status} /></dd></div>
              </dl>
              {notToday && !b.checked_in_at && (
                <div className="banner bn-warn mt-16"><Icon name="alert" /><span>This booking is for <b>{fmtDate(b.slot.slot_date)}</b>, not today. Check-in opens on that day.</span></div>
              )}
              {b.checked_in_at
                ? <p className="badge b-ok req-note mt-16">Checked in {fmtDateTime(b.checked_in_at)}{b.checked_in_by ? ` · by ${b.checked_in_by}` : ''}</p>
                : <div className="row-wrap mt-16">
                    <Button busy={busy} onClick={checkIn} disabled={notToday}>Confirm check-in</Button>
                    <Button variant="sec" onClick={() => { setResult(null); setCode('') }}>Clear</Button>
                  </div>}
            </Card>
          )}
        </div>
      </div>
    </AppLayout>
  )
}
