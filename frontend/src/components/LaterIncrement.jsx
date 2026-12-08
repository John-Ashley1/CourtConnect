import { Link } from 'react-router-dom'
import { useAuth } from '../auth'
import { ROLES, initials } from '../roles'
import EmptyState from './EmptyState'
import Card from './Card'

/** Clean state when a page's API answers with Spring's generic 404/405 (endpoint missing on this server), never a raw error. */
export default function LaterIncrement({ icon = 'clock', children }) {
  return (
    <EmptyState icon={icon} title="Not available yet">
      {children ?? 'This part of CourtConnect isn’t available on this server right now. The rest of the app still works.'}
    </EmptyState>
  )
}


/** The signed-in account, from GET /api/auth/me (real data). */
export function AccountCard() {
  const { user } = useAuth()
  const cfg = ROLES[user.role]
  const profile = cfg.groups.flatMap((g) => g.items).find((i) => i.icon === 'user')?.path
  return (
    <Card title="Your account" actions={profile && <Link className="card-link" to={profile}>Profile</Link>}>
      <div className="account">
        <span className="avatar avatar-lg" aria-hidden="true">{initials(user.fullName)}</span>
        <div className="min0">
          <b>{user.fullName}</b>
          <p className="muted">{user.email}</p>
          <span className="badge b-info">{cfg.label}</span>
        </div>
      </div>
    </Card>
  )
}
