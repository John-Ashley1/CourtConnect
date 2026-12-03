import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { STATUS } from '../../constants/status'
import { useAsync } from '../../hooks/useAsync'
import { listMyFacilities } from '../../services/facilityService'
import { cancelFacilityBooking, confirmFacilityBooking, getFacilityBookingHistory, listFacilityBookings, markRefunded } from '../../services/facilityBookingService'
import BookingHistory from '../../components/BookingHistory'
import { fmtBookingWhen, fmtDateTime, peso } from '../../utils/format'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import { StatusBadge } from '../../components/Badge'
import Button from '../../components/Button'
import Card from '../../components/Card'
import EmptyState from '../../components/EmptyState'
import Input from '../../components/Input'
import Modal, { ConfirmDialog } from '../../components/Modal'
import Select from '../../components/Select'
import { SkeletonPage } from '../../components/Skeleton'
import Table from '../../components/Table'
import { useToast } from '../../components/Toast'

const PAGE = 50
const PERIODS = [
  { value: 'upcoming', label: 'Upcoming' }, { value: 'today', label: 'Today' },
  { value: 'week', label: 'Last 7 days' }, { value: 'month', label: 'Last 30 days' }, { value: 'all', label: 'All dates' },
]
const STATUSES = Object.entries(STATUS.booking).map(([value, s]) => ({ value, label: s.label }))
const PAYMENTS = [
  { value: 'PAID', label: 'Paid' }, { value: 'REFUND_DUE', label: 'Refund due' }, { value: 'REFUNDED', label: 'Refunded' },
  { value: 'FAILED', label: 'Failed' }, { value: 'PENDING', label: 'Pending' }, { value: 'NONE', label: 'No online payment' },
]
const sum = (rows) => rows.reduce((a, b) => a + Number(b.payment?.amount ?? b.total_fee), 0)
// Same rules as the server: cancel only before a booking starts; confirm a Pending booking until it ends.
const hasStarted = (b) => new Date(`${b.slot.slot_date}T${b.slot.start_time}`).getTime() <= Date.now()
const hasEnded = (b) => new Date(`${b.slot.slot_date}T${b.end_time}`).getTime() <= Date.now()

/**
 * facility-bookings: search and filter booking records; confirm and cancel upcoming bookings; mark refunds of cancelled
 * paid bookings as returned (refunds are manual, SRS FR-075). ?q= &status= &payment= &facility= &period= prefill.
 */
export default function BookingRecords() {
  const toast = useToast()
  const [params, setParams] = useSearchParams()
  const [text, setText] = useState(params.get('q') ?? '')
  const q = params.get('q') ?? ''
  const status = params.get('status') ?? ''
  const facilityId = params.get('facility') ?? ''
  const payment = PAYMENTS.some((p) => p.value === params.get('payment')) ? params.get('payment') : ''
  const period = PERIODS.some((p) => p.value === params.get('period')) ? params.get('period') : 'upcoming'
  const [shown, setShown] = useState(PAGE)
  const [cancelling, setCancelling] = useState(null)
  const [confirming, setConfirming] = useState(null)
  const [refunding, setRefunding] = useState(null)
  const [history, setHistory] = useState(null)
  const [busy, setBusy] = useState(false)

  const set = (k, v) => { const p = new URLSearchParams(params); if (v) p.set(k, v); else p.delete(k); setParams(p, { replace: true }) }
  // Search as you type, after a short pause.
  useEffect(() => { const t = setTimeout(() => { if (text !== q) set('q', text.trim()) }, 300); return () => clearTimeout(t) }, [text]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => setShown(PAGE), [q, status, facilityId, period, payment])

  const facQ = useAsync(() => listMyFacilities(), [])
  const listQ = useAsync(() => listFacilityBookings({ q, status, facilityId, period, payment }), [q, status, facilityId, period, payment])

  const doConfirm = async () => {
    setBusy(true)
    try {
      const b = await confirmFacilityBooking(confirming.booking_id)
      listQ.setData((rows) => rows.map((r) => (r.booking_id === b.booking_id ? b : r)))
      toast(`${b.qr_code} confirmed. ${b.player?.full_name ?? 'The player'} was notified.`)
    } catch (ex) { toast(ex.message, 'err'); listQ.reload() } finally { setBusy(false); setConfirming(null) }
  }

  const doRefund = async () => {
    setBusy(true)
    try {
      const b = await markRefunded(refunding.booking_id)
      listQ.setData((rows) => rows.map((r) => (r.booking_id === b.booking_id ? b : r)).filter((r) => !payment || r.payment?.status === payment || r.booking_id === b.booking_id))
      toast(`Refund for ${b.qr_code} marked as returned. ${b.player?.full_name ?? 'The player'} was notified.`)
    } catch (ex) { toast(ex.message, 'err'); listQ.reload() } finally { setBusy(false); setRefunding(null) }
  }

  const doCancel = async () => {
    setBusy(true)
    try {
      const b = await cancelFacilityBooking(cancelling.booking_id)
      listQ.setData((rows) => rows.map((r) => (r.booking_id === b.booking_id ? b : r)))
      toast(b.payment?.status === 'REFUND_DUE'
        ? `${b.qr_code} cancelled. Return ${peso(b.payment.amount)} to ${b.player?.full_name ?? 'the player'}, then mark it refunded.`
        : `${b.qr_code} cancelled. ${b.player?.full_name ?? 'The player'} was notified.`)
    } catch (ex) { toast(ex.message, 'err') } finally { setBusy(false); setCancelling(null) }
  }

  return (
    <AppLayout title="Booking records" description="Review bookings at your facilities and cancel them when needed.">
      {!listQ.notBuilt && (<Card className="mb-16">
        <div className="toolbar mb-0">
          <Input id="bk-q" label="Search" type="search" placeholder="Booking ref or player" value={text} onChange={(e) => setText(e.target.value)} />
          <Select id="bk-st" label="Status" placeholder="All statuses" options={STATUSES} value={status} onChange={(e) => set('status', e.target.value)} />
          <Select id="bk-pay" label="Payment" placeholder="All payments" options={PAYMENTS} value={payment} onChange={(e) => set('payment', e.target.value)} />
          <Select id="bk-fac" label="Facility" placeholder="All my facilities" value={facilityId} onChange={(e) => set('facility', e.target.value)}
            options={(facQ.data ?? []).map((f) => ({ value: String(f.facility_id), label: f.name }))} />
          <Select id="bk-period" label="Dates" options={PERIODS} value={period} onChange={(e) => set('period', e.target.value === 'upcoming' ? '' : e.target.value)} />
        </div>
      </Card>)}

      <AsyncContent state={listQ} loading={<SkeletonPage kind="table" rows={5} />} errorTitle="Can’t load booking records"
        reassurance="No bookings were changed."
        isEmpty={(d) => !d.length}
        empty={q || status || payment || facilityId || period !== 'all'
          ? <EmptyState icon="search" title="No bookings match">Try a different search, status, payment or date range.</EmptyState>
          : <EmptyState icon="list" title="No bookings yet">Bookings at your facilities will appear here.</EmptyState>}>
        {(rows) => {
          // Paid = money kept: Paid payments of bookings that weren't cancelled. Refund due = money owed back to players.
          const paid = sum(rows.filter((b) => b.payment?.status === 'PAID' && b.status !== 'CANCELLED'))
          const owed = rows.filter((b) => b.payment?.status === 'REFUND_DUE')
          return <>
            <p className="b mb-12" aria-live="polite">
              {rows.length} {rows.length === 1 ? 'booking' : 'bookings'} · {peso(paid)} paid
              {owed.length > 0 && <> · <span className="refund-due-text">{peso(sum(owed))} refund due</span></>}
            </p>
            <Table caption="Booking records" rowKey={(b) => b.booking_id} rows={rows.slice(0, shown)} minWidth={880} columns={[
              { key: 'ref', label: 'Ref', render: (b) => <b className="nowrap">{b.qr_code}</b> },
              { key: 'player', label: 'Player', render: (b) => b.player?.full_name ?? '—' },
              { key: 'court', label: 'Court', render: (b) => <>{b.court.court_name}<br /><span className="muted xsmall">{b.facility.name}</span></> },
              { key: 'when', label: 'Date and time', render: (b) => fmtBookingWhen(b) },
              { key: 'fee', label: 'Fee', num: true, render: (b) => peso(b.total_fee) },
              { key: 'pay', label: 'Payment', render: (b) => (b.payment ? <>
                <StatusBadge kind="payment" status={b.payment.status} />
                {b.payment.status === 'REFUNDED' && b.payment.refunded_at && <><br /><span className="muted xsmall nowrap">
                  {fmtDateTime(b.payment.refunded_at)}{b.payment.refunded_by ? ` · ${b.payment.refunded_by}` : ''}</span></>}
              </> : '—') },
              { key: 'st', label: 'Status', render: (b) => <>
                <StatusBadge kind="booking" status={b.status} />
                {b.status === 'PENDING' && <><br /><span className="muted xsmall nowrap">Confirm by {fmtDateTime(b.payment_deadline).split(', ').pop()}</span></>}
                {b.status === 'CANCELLED' && <><br /><span className="muted xsmall nowrap">{b.cancelled_by === 'FACILITY_ADMIN' ? 'By your facility' : 'By the player'}</span></>}
                {b.checked_in_at && <><br /><span className="xsmall nowrap checked-in-text">Checked in {fmtDateTime(b.checked_in_at).split(', ').pop()}</span></>}
              </> },
              { key: 'act', label: <span className="sr-only">Actions</span>, render: (b) => {
                const active = (b.status === 'CONFIRMED' || b.status === 'PENDING') && !hasEnded(b)
                const refundDue = b.payment?.status === 'REFUND_DUE'
                return <div className="row-wrap nowrap-row">
                  <Button variant="link" size="sm" onClick={() => setHistory(b)} aria-label={`History of booking ${b.qr_code}`}>History</Button>
                  {active && b.status === 'PENDING' && <Button variant="link" size="sm" onClick={() => setConfirming(b)} aria-label={`Confirm booking ${b.qr_code}`}>Confirm</Button>}
                  {active && !hasStarted(b) && <Button variant="link" size="sm" className="danger-text" onClick={() => setCancelling(b)} aria-label={`Cancel booking ${b.qr_code}`}>Cancel</Button>}
                  {refundDue && <Button variant="sec" size="sm" onClick={() => setRefunding(b)} aria-label={`Mark the refund for ${b.qr_code} as returned`}>Mark as refunded</Button>}
                </div>
              } },
            ]} />
            {rows.length > shown && (
              <div className="row-wrap center mt-16">
                <Button variant="sec" onClick={() => setShown((n) => n + PAGE)}>Show {Math.min(PAGE, rows.length - shown)} more</Button>
                <span className="muted small">Showing {shown} of {rows.length}</span>
              </div>
            )}
            <p className="hint mt-16">Confirm a Pending booking once the player has arranged payment with you. Pending bookings that aren’t confirmed by their time limit expire automatically and the slot is released.</p>
            <p className="hint">Refunds aren’t automatic. When a booking paid online is cancelled its payment shows <b>Refund due</b>: return the money to the player, then press <b>Mark as refunded</b>.</p>
          </>
        }}
      </AsyncContent>

      <ConfirmDialog open={!!confirming} busy={busy} title={`Confirm booking ${confirming?.qr_code ?? ''}?`}
        confirmLabel="Confirm booking" cancelLabel="Not yet" onCancel={() => setConfirming(null)} onConfirm={doConfirm}>
        {confirming && `${confirming.player?.full_name} · ${confirming.court.court_name}
${fmtBookingWhen(confirming)}
Fee: ${peso(confirming.total_fee)}

Confirm only after the player has paid or arranged payment with you. The slot becomes Booked and the player is notified.`}
      </ConfirmDialog>

      <ConfirmDialog open={!!cancelling} danger busy={busy} title={`Cancel booking ${cancelling?.qr_code ?? ''}?`}
        confirmLabel="Cancel booking" cancelLabel="Keep booking" onCancel={() => setCancelling(null)} onConfirm={doCancel}>
        {cancelling && `${cancelling.player?.full_name} · ${cancelling.court.court_name}\n${fmtBookingWhen(cancelling)}\n\nThe slot is released and the player gets a notification. ${cancelling.payment?.status === 'PAID'
          ? `They paid ${peso(cancelling.payment.amount)} online. Refunds aren’t automatic: the payment will show Refund due until you return it and mark it refunded.`
          : 'Refunds aren’t automatic; handle any refund with the player directly.'} This can’t be undone.`}
      </ConfirmDialog>

      <Modal open={!!history} title={`Booking ${history?.qr_code ?? ''} history`} onClose={() => setHistory(null)}>
        {history && <>
          <p className="muted small mb-12">{history.player?.full_name} · {history.court.court_name} · {fmtBookingWhen(history)}</p>
          <BookingHistory load={() => getFacilityBookingHistory(history.booking_id)} deps={[history.booking_id]} />
        </>}
      </Modal>

      <ConfirmDialog open={!!refunding} busy={busy} title={`Mark the refund for ${refunding?.qr_code ?? ''} as returned?`}
        confirmLabel="Mark as refunded" cancelLabel="Not yet" onCancel={() => setRefunding(null)} onConfirm={doRefund}>
        {refunding && `Confirm you have returned ${peso(refunding.payment.amount)} to ${refunding.player?.full_name ?? 'the player'}. This can’t be undone.\n\n${refunding.court.court_name} · ${fmtBookingWhen(refunding)}${refunding.payment.provider_reference ? `\nXendit reference: ${refunding.payment.provider_reference}` : ''}\n\nThe player gets a notification that their refund is complete.`}
      </ConfirmDialog>
    </AppLayout>
  )
}
