import { useState } from 'react'
import { useAuth } from '../auth'
import { useAsync } from '../hooks/useAsync'
import { listMyNotifications, markAllRead, markRead, unreadCount } from '../services/notificationService'
import { timeAgo } from '../utils/format'
import AppLayout from '../components/AppLayout'
import AsyncContent from '../components/AsyncContent'
import { StatusBadge } from '../components/Badge'
import Button from '../components/Button'
import Card from '../components/Card'
import EmptyState from '../components/EmptyState'
import { SkeletonPage } from '../components/Skeleton'
import { useToast } from '../components/Toast'
import PushSettings from '../components/PushSettings'
import Pagination from '../components/Pagination'

/**
 * player-notifications / facility-notifications (FR-055 – FR-058): push notifications on/off for this device, the
 * notification list (all or unread), mark one or all as read.
 * Shared by players and facility administrators; the list comes from the signed-in user's role.
 */
export default function Notifications({ description = 'Updates about bookings, payments, reminders and games.' }) {
  const { user } = useAuth()
  const toast = useToast()
  const [filter, setFilter] = useState('all')
  const [page, setPage] = useState(0)
  const q = useAsync(() => listMyNotifications({ unread: filter === 'unread', page, size: 20 }), [user.role, filter, page])
  const countQ = useAsync(() => unreadCount(), [user.role])
  const unread = countQ.data ?? 0
  const show = (f) => { setFilter(f); setPage(0) }
  const [busy, setBusy] = useState(null)   // id being marked, or 'all': one request at a time (no double clicks)

  const readOne = async (n) => {
    if (busy) return
    setBusy(n.notification_id)
    try {
      await markRead(user.role, n.notification_id)
      q.setData((d) => ({ ...d, items: d.items.map((x) => (x.notification_id === n.notification_id ? { ...x, is_read: true } : x)) }))
      countQ.setData((c) => Math.max(0, (c ?? 1) - 1))
    } catch (ex) { toast(ex.message, 'err') } finally { setBusy(null) }
  }
  const readAll = async () => {
    if (busy) return
    setBusy('all')
    try {
      await markAllRead(user.role)
      if (filter === 'unread') q.reload(); else q.setData((d) => ({ ...d, items: d.items.map((x) => ({ ...x, is_read: true })) }))
      countQ.setData(0)
      toast('All notifications marked as read.')
    } catch (ex) { toast(ex.message, 'err') } finally { setBusy(null) }
  }

  return (
    <AppLayout title="Notifications" description={description}>
      <PushSettings userId={user.id} />
      <AsyncContent state={q} loading={<SkeletonPage rows={4} />} errorTitle="Can’t load notifications"
        reassurance="Notifications are still being recorded."
        isEmpty={(d) => !d.total_items && filter === 'all'}
        empty={<EmptyState icon="bell" title="No notifications yet">Booking and game updates will appear here.</EmptyState>}>
        {(data) => {
          const list = data.items
          return <>
            <div className="row-wrap mb-12">
              <div className="row-wrap" role="group" aria-label="Show">
                {[['all', filter === 'all' ? `All (${data.total_items})` : 'All'], ['unread', `Unread (${unread})`]].map(([k, label]) => (
                  <button key={k} type="button" className={'chip' + (filter === k ? ' on' : '')} aria-pressed={filter === k} onClick={() => show(k)}>{label}</button>
                ))}
              </div>
              <span className="grow" />
              <Button variant="link" size="sm" icon="check" disabled={!unread || (busy && busy !== 'all')} busy={busy === 'all'} onClick={readAll}>Mark all as read</Button>
            </div>
            {!list.length ? (
              <EmptyState icon="check" title="You’re all caught up">No unread notifications.</EmptyState>
            ) : (
              <Card className="pad-list">
                <ul className="plain">
                  {list.map((n) => (
                    <li className={'list-row' + (n.is_read ? '' : ' unread')} key={n.notification_id}>
                      <StatusBadge kind="notification" status={n.type} />
                      <div className="grow min0">
                        <p className={n.is_read ? 'note-text' : 'note-text b'}>{n.message}</p>
                        <p className="muted xsmall mt-2">{timeAgo(n.sent_at)}</p>
                      </div>
                      {!n.is_read && <>
                        <span className="sr-only">Unread</span>
                        <i className="unread-dot" aria-hidden="true" />
                        <Button variant="link" size="sm" busy={busy === n.notification_id} disabled={!!busy} onClick={() => readOne(n)}>Mark read</Button>
                      </>}
                    </li>
                  ))}
                </ul>
              </Card>
            )}
            <Pagination data={data} onPage={setPage} busy={q.status === 'loading'} label="notifications" />
          </>
        }}
      </AsyncContent>

    </AppLayout>
  )
}
