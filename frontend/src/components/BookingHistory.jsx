import { useAsync } from '../hooks/useAsync'
import { fmtDateTime } from '../utils/format'
import { StatusBadge } from './Badge'
import Skeleton from './Skeleton'

const WHO = { PLAYER: 'Player', FACILITY_ADMIN: 'Facility', PAYMENT: 'Payment', SYSTEM: 'CourtConnect' }

/**
 * FR-059: a booking's recorded history – each status change (or note, e.g. check-in, refund) with who and when.
 *   load: () => Promise<[{ from_status, to_status, actor_role, actor_name, note, created_at }]>
 *   you: label for the player's own actions on the player side ("You").
 */
export default function BookingHistory({ load, deps = [], you }) {
  const q = useAsync(load, deps)
  if (q.status === 'loading') return <Skeleton height={80} radius={10} />
  if (q.status === 'error') return <p className="muted small">Can’t load the history right now.</p>
  if (!q.data.length) return <p className="muted small">No history recorded yet.</p>
  return (
    <ol className="plain timeline" aria-label="Booking history">
      {q.data.map((e, i) => (
        <li key={i}>
          <span className="timeline-dot" aria-hidden="true" />
          <div className="min0">
            <p className="small">
              {e.from_status !== e.to_status
                ? <><StatusBadge kind="booking" status={e.to_status} /> <span className="muted">{e.note}</span></>
                : <b>{e.note}</b>}
            </p>
            <p className="muted xsmall mt-2">
              {fmtDateTime(e.created_at)} · {e.actor_role === 'PLAYER' && you ? you : WHO[e.actor_role] ?? e.actor_role}
              {e.actor_name ? ` (${e.actor_name})` : ''}
            </p>
          </div>
        </li>
      ))}
    </ol>
  )
}
