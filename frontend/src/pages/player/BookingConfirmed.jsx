import { Link, useParams } from 'react-router-dom'
import { useAuth } from '../../auth'
import { useAsync } from '../../hooks/useAsync'
import { getBooking, getBookingHistory } from '../../services/bookingService'
import BookingHistory from '../../components/BookingHistory'
import { areaOf, fmtDateLong, fmtDateTime, fmtTimeRange, peso } from '../../utils/format'
import { directionsUrl } from '../../utils/maps'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import { StatusBadge } from '../../components/Badge'
import Button from '../../components/Button'
import Card from '../../components/Card'
import Icon from '../../components/Icon'
import QrCode from '../../components/QrCode'
import { SkeletonPage } from '../../components/Skeleton'
import WeatherCard from '../../components/WeatherCard'

const hasEnded = (b) => new Date(`${b.slot.slot_date}T${b.end_time}`).getTime() <= Date.now()

/**
 * player-booking-confirmed (FR-026, FR-027): the booking's QR confirmation and its booking and payment details,
 * for every status. Confirmed → QR code (and the check-in once the facility has scanned it, FR-028);
 * Pending → link to pay; Cancelled / Expired → what happened, and the refund status of a paid booking.
 */
export default function BookingConfirmed() {
  const { bookingId } = useParams()
  const q = useAsync(() => getBooking(bookingId), [bookingId])
  const b = q.status === 'ready' ? q.data : null
  const fresh = b?.status === 'CONFIRMED' && !hasEnded(b) && !b.checked_in_at

  return (
    <AppLayout title={fresh ? 'You’re booked!' : 'Booking details'}
      description={fresh ? 'Your booking is confirmed. Show this QR code at the facility to check in.' : 'Your booking and payment details.'}>
      <AsyncContent state={q} loading={<SkeletonPage kind="cards" rows={2} />} errorTitle="Can’t load this booking"
        reassurance="Your booking hasn’t changed. We just can’t show it right now.">
        {(b) => <Details b={b} />}
      </AsyncContent>
    </AppLayout>
  )
}

function Details({ b }) {
  const { user } = useAuth()
  const ended = hasEnded(b)
  return (
    <div className="split align-start">
      <StatusCard b={b} ended={ended} />

      <div className="split-main stack">
        <Card title="Booking details">
          <dl className="facts-grid">
            <div><dt>Booking code</dt><dd>{b.qr_code}</dd></div>
            <div><dt>Status</dt><dd><StatusBadge kind="booking" status={b.status} /></dd></div>
            <div><dt>Facility</dt><dd>{b.facility.name}</dd></div>
            <div><dt>Court</dt><dd>{b.court.court_name} · {b.court.is_indoor ? 'Indoor' : 'Outdoor'}</dd></div>
            <div><dt>Date</dt><dd>{fmtDateLong(b.slot.slot_date)}</dd></div>
            <div><dt>Time</dt><dd>{fmtTimeRange(b.slot.start_time, b.end_time)} ({b.hours} hr)</dd></div>
            <div><dt>Booked by</dt><dd>{user.fullName}</dd></div>
            <div><dt>Booked on</dt><dd>{fmtDateTime(b.created_at)}</dd></div>
            <div><dt>Address</dt><dd>{areaOf(b.facility.address)}</dd></div>
            <div><dt>Facility contact</dt><dd>{b.facility.phone}</dd></div>
            {b.status === 'CANCELLED' && <div><dt>Cancelled</dt><dd>{fmtDateTime(b.cancelled_at)} · {b.cancelled_by === 'FACILITY_ADMIN' ? 'by the facility' : 'by you'}</dd></div>}
            {b.checked_in_at && <div><dt>Checked in</dt><dd>{fmtDateTime(b.checked_in_at)}</dd></div>}
          </dl>
        </Card>

        <PaymentCard b={b} />

        <Card title="History" subtitle="Everything that happened to this booking.">
          <div className="mt-12"><BookingHistory load={() => getBookingHistory(b.booking_id)} deps={[b.booking_id, b.status, b.checked_in_at]} you="You" /></div>
        </Card>

        {(b.status === 'CONFIRMED' || b.status === 'PENDING') && !ended && !b.court.is_indoor && (
          <Card title="Weather at your playing time">
            <div className="mt-12"><WeatherCard courtId={b.court.court_id} date={b.slot.slot_date} time={b.slot.start_time} /></div>
          </Card>
        )}

        {b.status === 'CONFIRMED' && !ended && (
          <div className="banner bn-info"><Icon name="bell" />
            <span>We’ll remind you 2 hours before your game. To get it on this device even when CourtConnect is closed, turn on push in <Link to="/player/notifications">Notifications</Link>.</span>
          </div>
        )}
        <div className="row-wrap">
          <Button to="/player/bookings">Go to my bookings</Button>
          {b.status === 'CONFIRMED' && !ended && <>
            <Button variant="sec" icon="map" href={directionsUrl(b.facility)}>Directions</Button>
            <Button variant="sec" to={`/player/games/new?bookingId=${b.booking_id}`}>Post an open game for this slot</Button>
          </>}
          {(b.status === 'CANCELLED' || b.status === 'EXPIRED') && (
            <Button variant="sec" to={`/player/courts/${b.court.court_id}`}>Book this court again</Button>
          )}
        </div>
      </div>
    </div>
  )
}

/** Left card: the QR code for a confirmed booking, otherwise what state the booking is in. */
function StatusCard({ b, ended }) {
  if (b.status === 'CONFIRMED') {
    return (
      <Card className="qr-card">
        <StatusBadge kind="booking" status="CONFIRMED" />
        <QrCode value={b.qr_code} size={200} caption={null} />
        <b className="ref">{b.qr_code}</b>
        {b.checked_in_at
          ? <p className="badge b-ok req-note">Checked in {fmtDateTime(b.checked_in_at)}</p>
          : ended
            ? <p className="muted small">This booking has ended.</p>
            : <p className="muted small">Show this QR code at the facility. Staff scan it to check you in, from 1 hour before your start time.</p>}
      </Card>
    )
  }
  if (b.status === 'PENDING') {
    return (
      <Card className="qr-card">
        <StatusBadge kind="booking" status="PENDING" />
        <span className="state-icon" aria-hidden="true"><Icon name="clock" size={28} /></span>
        <b>Waiting for payment</b>
        <p className="muted small">Your QR code appears once the booking is paid or confirmed by the facility.</p>
        <Button to={`/player/checkout/${b.booking_id}`}>Pay or view booking</Button>
      </Card>
    )
  }
  return (
    <Card className="qr-card">
      <StatusBadge kind="booking" status={b.status} />
      <span className="state-icon state-icon-err" aria-hidden="true"><Icon name={b.status === 'EXPIRED' ? 'clock' : 'ban'} size={28} /></span>
      <b>{b.status === 'EXPIRED' ? 'Not paid in time' : b.cancelled_by === 'FACILITY_ADMIN' ? 'Cancelled by the facility' : 'You cancelled this booking'}</b>
      <p className="muted small">There’s no QR code for this booking. The slot was released for others.</p>
    </Card>
  )
}

/** FR-027: payment details, including refunds of cancelled paid bookings (manual, FR-075). */
function PaymentCard({ b }) {
  const p = b.payment
  if (!p) {
    return (
      <Card title="Payment">
        <dl className="facts-grid">
          <div><dt>Booking fee</dt><dd>{peso(b.total_fee)}</dd></div>
          <div><dt>Payment</dt><dd>{b.status === 'CONFIRMED' ? `Arranged with ${b.facility.name}` : b.status === 'PENDING' ? 'Not paid yet' : 'No payment was made'}</dd></div>
        </dl>
        {b.status === 'CONFIRMED' && <p className="hint">The facility confirmed this booking. Arrange payment with them (contact {b.facility.phone}).</p>}
      </Card>
    )
  }
  return (
    <Card title="Payment">
      <dl className="facts-grid">
        <div><dt>Amount</dt><dd>{peso(p.amount)}</dd></div>
        <div><dt>Method</dt><dd>{p.method && p.method !== 'Xendit' ? `${p.method} via Xendit` : 'Xendit'}</dd></div>
        <div><dt>Payment status</dt><dd><StatusBadge kind="payment" status={p.status} /></dd></div>
        <div><dt>Xendit reference</dt><dd className="ref-id xsmall">{p.provider_reference ?? '—'}</dd></div>
        {p.paid_at && <div><dt>Paid on</dt><dd>{fmtDateTime(p.paid_at)}</dd></div>}
        {p.refunded_at && <div><dt>Refunded on</dt><dd>{fmtDateTime(p.refunded_at)}</dd></div>}
      </dl>
      {p.status === 'REFUND_DUE' && <p className="hint">Refund due: {b.facility.name} will return your {peso(p.amount)}. Refunds are handled by the facility, not automatically (contact {b.facility.phone}).</p>}
      {p.status === 'FAILED' && <p className="hint">This payment didn’t go through. You weren’t charged.</p>}
    </Card>
  )
}
