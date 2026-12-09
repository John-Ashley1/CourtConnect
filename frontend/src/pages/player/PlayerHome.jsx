import { Link } from 'react-router-dom'
import { useAuth } from '../../auth'
import { greeting } from '../../greeting'
import { SPORTS } from '../../constants/status'
import { useAsync } from '../../hooks/useAsync'
import { listMyBookings } from '../../services/bookingService'
import { listOpenGames } from '../../services/gameService'
import { listMyNotifications } from '../../services/notificationService'
import { fmtBookingWhen, fmtGameWhen, peso, timeAgo } from '../../utils/format'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import Badge, { StatusBadge } from '../../components/Badge'
import Button from '../../components/Button'
import Card from '../../components/Card'
import EmptyState from '../../components/EmptyState'
import { AccountCard } from '../../components/LaterIncrement'
import { SkeletonPage } from '../../components/Skeleton'
import WeatherCard from '../../components/WeatherCard'

const isUpcoming = (b) => (b.status === 'PENDING' || b.status === 'CONFIRMED') && new Date(`${b.slot.slot_date}T${b.end_time}`).getTime() > Date.now()

/** player-home: next booking (with weather), quick search, account, open games with spots, latest notifications. */
export default function PlayerHome() {
  const { user } = useAuth()
  const q = useAsync(() => listMyBookings({ view: 'current', size: 20 }).then((p) => p.items), [])   // the next few; My bookings pages through the rest
  return (
    <AppLayout title="Home" description={`${greeting(user.fullName)} Here is what is coming up.`}
      actions={<>
        <Button to="/player/courts" icon="search">Find courts</Button>
        <Button to="/player/games/new" variant="sec" icon="plus">Post a game</Button>
      </>}>
      <div className="dash-grid dash-grid-3">
        <Card title="Your next booking" actions={<Link className="card-link" to="/player/bookings">All bookings</Link>}>
          <AsyncContent state={q} loading={<SkeletonPage rows={1} />} errorTitle="Can’t load your bookings">
            {(rows) => {
              const upcoming = rows.filter(isUpcoming)
              const b = upcoming[0]
              if (!b) return (
                <EmptyState compact icon="ticket" title="No upcoming bookings" action={<Button size="sm" to="/player/courts">Find a court</Button>}>
                  Book a court and it shows up here.
                </EmptyState>
              )
              return (
                <div className="stack-12">
                  <div className="row-wrap gap-8"><b className="md">{b.court.court_name}</b><StatusBadge kind="booking" status={b.status} /></div>
                  <p className="muted small">{b.facility.name} · {fmtBookingWhen(b)}</p>
                  <p className="xsmall">Ref {b.qr_code} · {peso(b.total_fee)}</p>
                  {!b.court.is_indoor && <WeatherCard compact courtId={b.court.court_id} date={b.slot.slot_date} time={b.slot.start_time} />}
                  <div className="row-wrap">
                    {b.status === 'PENDING'
                      ? <Button size="sm" to={`/player/checkout/${b.booking_id}`}>View booking</Button>
                      : <Button size="sm" icon="qr" to={`/player/bookings/${b.booking_id}/confirmed`}>Show QR</Button>}
                    {upcoming.length > 1 && <span className="muted xsmall">+{upcoming.length - 1} more upcoming</span>}
                  </div>
                </div>
              )
            }}
          </AsyncContent>
        </Card>
        <Card title="Quick search">
          <p className="muted small">Pick a sport to see courts near you.</p>
          <div className="chips mt-14">
            {SPORTS.map((s) => <Link key={s} className="chip" to={`/player/courts?sport=${encodeURIComponent(s)}`}>{s}</Link>)}
          </div>
        </Card>
        <AccountCard />
      </div>
      <div className="dash-grid dash-grid-2">
        <Card title="Open games near you" actions={<Link className="card-link" to="/player/games">See all</Link>}>
          <OpenGamesPreview />
        </Card>
        <Card title="Latest notifications" actions={<Link className="card-link" to="/player/notifications">View all</Link>}>
          <LatestNotifications />
        </Card>
      </div>
    </AppLayout>
  )
}

/** FR-043: the next few games with open spots, posted by other players. */
function OpenGamesPreview() {
  const q = useAsync(() => listOpenGames({ openOnly: true }), [])
  return (
    <AsyncContent state={q} loading={<SkeletonPage rows={2} />} errorTitle="Can’t load open games"
      isEmpty={(d) => !d.length}
      empty={<EmptyState compact icon="users" title="No open games right now" action={<Button size="sm" to="/player/games/new">Post a game</Button>}>
        Post one and other players can ask to join.
      </EmptyState>}>
      {(games) => (
        <ul className="plain">
          {games.slice(0, 3).map((g) => (
            <li className="list-row" key={g.game_id}>
              <div className="grow min0">
                <div className="row-wrap gap-6"><b className="small">{g.title}</b><Badge tone="info">{g.sport_type}</Badge></div>
                <p className="muted xsmall">{fmtGameWhen(g.game_schedule, g.duration_minutes)} · {g.max_players - g.players_joined} of {g.max_players} spots left</p>
              </div>
              <Button size="sm" variant="sec" to="/player/games">{g.my_request ? 'View' : 'Join'}</Button>
            </li>
          ))}
        </ul>
      )}
    </AsyncContent>
  )
}

/** FR-057: the three most recent notifications. */
function LatestNotifications() {
  const q = useAsync(() => listMyNotifications({ size: 3 }).then((p) => p.items), [])
  return (
    <AsyncContent state={q} loading={<SkeletonPage rows={2} />} errorTitle="Can’t load notifications"
      isEmpty={(d) => !d.length}
      empty={<EmptyState compact icon="bell" title="No notifications yet">Booking and game updates will show up here.</EmptyState>}>
      {(items) => (
        <ul className="plain">
          {items.slice(0, 3).map((n) => (
            <li className={'list-row' + (n.is_read ? '' : ' unread')} key={n.notification_id}>
              <StatusBadge kind="notification" status={n.type} />
              <div className="grow min0">
                <p className={'small' + (n.is_read ? '' : ' b')}>{n.message}</p>
                <p className="muted xsmall mt-2">{timeAgo(n.sent_at)}</p>
              </div>
            </li>
          ))}
        </ul>
      )}
    </AsyncContent>
  )
}
