import { useEffect, useState } from 'react'
import { useAsync } from '../../hooks/useAsync'
import { useCountdown } from '../../hooks/useCountdown'
import { cancelBooking, listMyBookings } from '../../services/bookingService'
import { fmtBookingWhen, fmtCountdown, fmtDateTime, peso } from '../../utils/format'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import { StatusBadge } from '../../components/Badge'
import Button from '../../components/Button'
import EmptyState from '../../components/EmptyState'
import Modal, { ConfirmDialog } from '../../components/Modal'
import QrCode from '../../components/QrCode'
import { SkeletonPage } from '../../components/Skeleton'
import Tabs, { TabPanel } from '../../components/Tabs'
import { useToast } from '../../components/Toast'
import Pagination from '../../components/Pagination'

const PAGE_SIZE = 10

const startsAt = (b) => new Date(`${b.slot.slot_date}T${b.slot.start_time}`).getTime()
const endsAt = (b) => new Date(`${b.slot.slot_date}T${b.end_time}`).getTime()
/** Current = not over yet and still Pending or Confirmed. Everything else is Previous (FR-052). */
const isCurrent = (b) => (b.status === 'PENDING' || b.status === 'CONFIRMED') && endsAt(b) > Date.now()
/** Eligible to cancel (FR-053): current and not started yet. The server checks the same rule. */
const canCancel = (b) => isCurrent(b) && startsAt(b) > Date.now()

/** player-my-bookings: current/previous tabs (paged on the server), QR, pay now, cancel. */
export default function MyBookings() {
  const toast = useToast()
  const [tab, setTab] = useState('cur')
  const [page, setPage] = useState(0)
  const q = useAsync(() => listMyBookings({ view: tab === 'cur' ? 'current' : 'previous', page, size: PAGE_SIZE }), [tab, page])
  const [qr, setQr] = useState(null)
  const [cancelling, setCancelling] = useState(null)
  const [busy, setBusy] = useState(false)
  // Tab counts stay visible while the next page loads.
  const [counts, setCounts] = useState(null)
  useEffect(() => { if (q.data) setCounts({ cur: q.data.current_count, prev: q.data.previous_count }) }, [q.data])
  const changeTab = (t) => { setTab(t); setPage(0) }

  const doCancel = async () => {
    setBusy(true)
    try {
      const updated = await cancelBooking(cancelling.booking_id)
      toast(`Booking ${updated.qr_code} cancelled. The slot is available again.`)
      setCancelling(null)
      q.reload()   // it moves from Current to Previous, and the counts change
    } catch (ex) {
      toast(ex.message, 'err')
      setCancelling(null)
      q.reload() // e.g. it started, expired or was cancelled by the facility in the meantime
    } finally { setBusy(false) }
  }

  const noneAtAll = counts && counts.cur + counts.prev === 0
  return (
    <AppLayout title="My bookings" description="Your current and previous bookings, QR codes and cancellations."
      actions={<><Button variant="sec" to="/player/payments" icon="card">Payment history</Button><Button to="/player/courts" icon="plus">Book a court</Button></>}>
      {noneAtAll ? (
        <EmptyState icon="ticket" title="No bookings yet" action={<Button to="/player/courts">Find a court</Button>}>
          When you book a court, it shows up here with its QR code.
        </EmptyState>
      ) : <>
        <Tabs idPrefix="bk" label="Booking period" value={tab} onChange={changeTab}
          tabs={[{ id: 'cur', label: 'Current', count: counts?.cur }, { id: 'prev', label: 'Previous', count: counts?.prev }]} />
        <TabPanel idPrefix="bk" value={tab}>
          <AsyncContent state={q} loading={<SkeletonPage rows={4} />} errorTitle="Can’t load your bookings"
            reassurance="Your bookings haven’t changed."
            isEmpty={(d) => !d.items.length}
            empty={<EmptyState icon="ticket" title={tab === 'cur' ? 'No upcoming bookings' : 'No previous bookings'}
              action={tab === 'cur' && <Button to="/player/courts">Find a court</Button>}>
              {tab === 'cur' ? 'Bookings you make will show up here.' : 'Past, cancelled and expired bookings show up here.'}
            </EmptyState>}>
            {(data) => <>
              <div className="stack-12">
                {data.items.map((b) => (
                  <BookingRow key={b.booking_id} b={b} current={tab === 'cur' && isCurrent(b)} onQr={() => setQr(b)} onCancel={() => setCancelling(b)} />
                ))}
              </div>
              <Pagination data={data} onPage={setPage} busy={q.status === 'loading'} label="bookings" />
            </>}
          </AsyncContent>
        </TabPanel>
      </>}

      <Modal open={!!qr} title={qr?.qr_code ?? ''} onClose={() => setQr(null)}
        footer={<>
          <Button variant="sec" to={qr ? `/player/bookings/${qr.booking_id}/confirmed` : '#'}>Booking details</Button>
          <Button onClick={() => setQr(null)}>Close</Button>
        </>}>
        {qr && <div className="qr-modal">
          <QrCode value={qr.qr_code} size={200} caption={null} />
          <p className="muted small">{qr.court.court_name} · {qr.facility.name} · {fmtBookingWhen(qr)}</p>
          <p className="hint">Show this code at the facility to check in.</p>
        </div>}
      </Modal>

      <ConfirmDialog open={!!cancelling} danger busy={busy} title={`Cancel booking ${cancelling?.qr_code ?? ''}?`}
        confirmLabel="Cancel booking" cancelLabel="Keep booking" onCancel={() => setCancelling(null)} onConfirm={doCancel}>
        {cancelling && `${cancelling.court.court_name} · ${fmtBookingWhen(cancelling)}\n\nThe slot will be released and the facility will be notified. This can’t be undone.\n\n${cancelling.payment?.status === 'PAID'
          ? `You’ll get your ${peso(cancelling.payment.amount)} back from the facility. Refunds are handled by the facility, not automatically.`
          : 'Refunds aren’t automatic; contact the facility about payment.'}`}
      </ConfirmDialog>
    </AppLayout>
  )
}

function BookingRow({ b, current, onQr, onCancel }) {
  const pending = current && b.status === 'PENDING'
  return (
    <article className="card booking-row">
      <div className="grow min0">
        <div className="row-wrap gap-8"><b className="md">{b.court.court_name}</b><StatusBadge kind="booking" status={b.status} /></div>
        <p className="muted small mt-2">{b.facility.name} · {fmtBookingWhen(b)}</p>
        <p className="xsmall mt-2">Ref {b.qr_code} · {peso(b.total_fee)}</p>
        {pending && <PayDeadline deadline={b.payment_deadline} />}
        {b.checked_in_at && <p className="xsmall mt-2 checked-in-text">Checked in {fmtDateTime(b.checked_in_at)}</p>}
        {current && b.status === 'CONFIRMED' && startsAt(b) <= Date.now() && <p className="hint">In progress now. Bookings can only be cancelled before they start.</p>}
        {b.status === 'CANCELLED' && <p className="hint">{b.cancelled_by === 'FACILITY_ADMIN' ? 'Cancelled by the facility.' : 'Cancelled by you.'}</p>}
        {b.payment?.status === 'REFUND_DUE' && (
          <p className="refund-note"><StatusBadge kind="payment" status="REFUND_DUE" />
            <span>Refund due – the facility will return your {peso(b.payment.amount)} payment.</span></p>
        )}
        {b.payment?.status === 'REFUNDED' && (
          <p className="refund-note"><StatusBadge kind="payment" status="REFUNDED" />
            <span>{peso(b.payment.amount)} returned{b.payment.refunded_at ? ` on ${fmtDateTime(b.payment.refunded_at)}` : ''}.</span></p>
        )}
        {b.status === 'EXPIRED' && <p className="hint">Not paid or confirmed in time, so the slot was released.</p>}
      </div>
      <div className="row-wrap">
        {b.status === 'CONFIRMED' && <Button variant="sec" size="sm" icon="qr" onClick={onQr}>Show QR</Button>}
        {pending && <Button size="sm" to={`/player/checkout/${b.booking_id}`}>View booking</Button>}
        {!pending && <Button variant="link" size="sm" to={`/player/bookings/${b.booking_id}/confirmed`} aria-label={`Details of booking ${b.qr_code}`}>Details</Button>}
        {canCancel(b) && <Button variant="link" size="sm" className="danger-text" onClick={onCancel} aria-label={`Cancel booking ${b.qr_code}`}>Cancel</Button>}
      </div>
    </article>
  )
}

function PayDeadline({ deadline }) {
  const secs = useCountdown(deadline)
  return <p className="hint warn-text">{secs > 0 ? <>Must be paid or confirmed within <b className="tabular">{fmtCountdown(secs)}</b> or the slot is released.</> : 'Time ran out. Refresh to see the update.'}</p>
}
