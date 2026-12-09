import { useLocation } from 'react-router-dom'
import { useAuth } from '../auth'
import { homeFor } from '../roles'
import AppLayout from '../components/AppLayout'
import Button from '../components/Button'
import EmptyState from '../components/EmptyState'

/**
 * Unknown address. Inside a signed-in area it keeps the menu (AppLayout); elsewhere it is a plain page.
 * Shown instead of silently redirecting, so a mistyped or outdated link is clearly reported.
 */
export default function NotFound({ inApp }) {
  const { user } = useAuth()
  const { pathname } = useLocation()
  const home = user ? homeFor(user.role) : '/'
  const state = (
    <EmptyState icon="search" title="Page not found"
      action={<Button to={home}>{user ? 'Go to your dashboard' : 'Go to the home page'}</Button>}>
      There’s no page at <code>{pathname}</code>. Check the address, or use the menu.
    </EmptyState>
  )
  if (inApp) return <AppLayout title="Page not found">{state}</AppLayout>
  return <div className="boot">{state}</div>
}
