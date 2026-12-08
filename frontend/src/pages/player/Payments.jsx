import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useAsync } from '../../hooks/useAsync'
import { listMyPayments } from '../../services/paymentService'
import { fmtDate, fmtDateTime, fmtTimeRange, peso } from '../../utils/format'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import { StatusBadge } from '../../components/Badge'
import Button from '../../components/Button'
import EmptyState from '../../components/EmptyState'
import { SkeletonPage } from '../../components/Skeleton'
import Table from '../../components/Table'
import Pagination from '../../components/Pagination'

/**
 * player-payments (FR-027): every online payment attempt through Xendit, newest first, with its status.
 * A failed or expired attempt was never charged; the booking it belongs to shows what happened next.
 */
export default function Payments() {
  const [page, setPage] = useState(0)
  const q = useAsync(() => listMyPayments({ page, size: 20 }), [page])
  return (
    <AppLayout title="Payments" description="Your online payments through Xendit, newest first."
      actions={<Button variant="sec" to="/player/bookings" icon="ticket">My bookings</Button>}>
      <AsyncContent state={q} loading={<SkeletonPage kind="table" rows={4} />} errorTitle="Can’t load your payments"
        isEmpty={(d) => !d.total_items}
        empty={<EmptyState icon="card" title="No payments yet" action={<Button to="/player/courts">Find a court</Button>}>
          Payments you make for bookings through Xendit (GCash, Maya or card) appear here.
        </EmptyState>}>
        {(data) => <>
          <PaymentSummary data={data} />
          <Table caption="Payment history" minWidth={760} rowKey={(p) => p.payment_id} rows={data.items} columns={[
            { key: 'when', label: 'Started', render: (p) => <span className="nowrap">{fmtDateTime(p.created_at)}</span> },
            { key: 'booking', label: 'Booking', render: (p) => <>
              <b>{p.court_name}</b> · {p.facility_name}
              <br /><span className="muted xsmall">{p.qr_code} · {fmtDate(p.slot_date)}, {fmtTimeRange(p.start_time, p.end_time)}</span>
            </> },
            { key: 'method', label: 'Method', render: (p) => (p.method === 'Xendit' ? <span className="muted">Not chosen</span> : p.method) },
            { key: 'amount', label: 'Amount', num: true, render: (p) => peso(p.amount) },
            { key: 'status', label: 'Status', render: (p) => <>
              <StatusBadge kind="payment" status={p.status} />
              {p.status === 'PAID' && p.paid_at && <><br /><span className="muted xsmall nowrap">{fmtDateTime(p.paid_at)}</span></>}
              {p.status === 'FAILED' && <><br /><span className="muted xsmall nowrap">Not charged</span></>}
              {p.status === 'REFUND_DUE' && <><br /><span className="muted xsmall nowrap">The facility will return it</span></>}
            </> },
            { key: 'ref', label: 'Xendit reference', render: (p) => <span className="ref-id xsmall">{p.provider_reference ?? '—'}</span> },
            { key: 'go', label: <span className="sr-only">Actions</span>, render: (p) => <PaymentAction p={p} /> },
          ]} />
          <Pagination data={data} onPage={setPage} busy={q.status === 'loading'} label="payments" />
          <p className="hint mt-12">Failed payments were not charged. A Pending booking can be paid again until its time limit runs out.
            If you cancel a paid booking, the facility returns your payment (it shows Refund due, then Refunded).</p>
        </>}
      </AsyncContent>
    </AppLayout>
  )
}

/** Totals over all of the player's payments (from the server, not only this page). */
function PaymentSummary({ data }) {
  return (
    <div className="kpi-grid mb-16">
      <div className="kpi"><span>Paid</span><b>{peso(data.paid_total)}</b><p>{data.paid_count} {data.paid_count === 1 ? 'payment' : 'payments'}</p></div>
      <div className="kpi"><span>Failed or not finished</span><b>{data.failed_count}</b><p>never charged</p></div>
      <div className="kpi"><span>Waiting for Xendit</span><b>{data.pending_count}</b><p>open checkouts</p></div>
    </div>
  )
}

function PaymentAction({ p }) {
  if (p.status === 'PAID' && p.booking_status === 'CONFIRMED')
    return <Link className="card-link" to={`/player/bookings/${p.booking_id}/confirmed`}>View QR</Link>
  if (p.booking_status === 'PENDING')
    return <Link className="card-link" to={`/player/checkout/${p.booking_id}`}>{p.status === 'PENDING' ? 'Check status' : 'Pay again'}</Link>
  return <span className="muted xsmall">Booking {p.booking_status.toLowerCase()}</span>
}
