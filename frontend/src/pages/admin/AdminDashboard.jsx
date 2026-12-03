import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../../auth'
import { greeting } from '../../greeting'
import { ROLE_LABELS, STATUS } from '../../constants/status'
import { useAsync } from '../../hooks/useAsync'
import { getSystemSummary } from '../../services/adminService'
import { peso } from '../../utils/format'
import AppLayout from '../../components/AppLayout'
import AsyncContent from '../../components/AsyncContent'
import Badge, { StatusBadge } from '../../components/Badge'
import Card from '../../components/Card'
import { AccountCard } from '../../components/LaterIncrement'
import PeakHoursChart, { peakSentence } from '../../components/PeakHoursChart'
import { SkeletonPage } from '../../components/Skeleton'
import { Segmented } from '../../components/Tabs'

const SERVICES = [
  ['maps', 'Maps', 'OpenStreetMap (no key needed)'],
  ['payments', 'Online payment', 'Xendit'],
  ['weather', 'Weather', 'OpenWeatherMap'],
  ['push', 'Push notifications', 'Firebase Cloud Messaging'],
]

/** admin-dashboard (FR-066): system-wide accounts, bookings, busiest facilities and hours, external services. */
export default function AdminDashboard() {
  const { user } = useAuth()
  const [days, setDays] = useState(30)
  const q = useAsync(() => getSystemSummary({ days }), [days])

  return (
    <AppLayout title="Dashboard" description={`${greeting(user.fullName)} System-wide overview of accounts, facilities and bookings.`}
      actions={<Segmented label="Period" value={days} onChange={setDays} options={[{ value: 7, label: '7 days' }, { value: 30, label: '30 days' }, { value: 90, label: '90 days' }]} />}>
      <AsyncContent state={q} loading={<SkeletonPage kind="cards" rows={2} />} errorTitle="Can’t load the system summary"
        reassurance="Nothing was changed.">
        {(s) => <>
          <div className="kpi-grid kpi-6">
            <div className="kpi"><span>Accounts</span><b>{s.users.total}</b><p>{s.users.deactivated} deactivated</p></div>
            <div className="kpi"><span>Facilities</span><b>{s.facilities}</b><p>{s.courts} courts</p></div>
            <div className="kpi"><span>Bookings</span><b>{s.bookings.total}</b><p>Last {s.days} days</p></div>
            <div className="kpi"><span>Confirmed</span><b>{s.bookings.CONFIRMED}</b><p>{s.bookings.total ? Math.round((s.bookings.CONFIRMED / s.bookings.total) * 100) : 0}% of bookings</p></div>
            <div className="kpi"><span>Paid online</span><b>{peso(s.paid_value).replace('.00', '')}</b><p>Confirmed and paid</p></div>
            <div className="kpi"><span>Players</span><b>{s.users.PLAYER}</b><p>{s.users.FACILITY_ADMIN} facility admins</p></div>
          </div>

          <div className="dash-grid dash-grid-3">
            <Card title="Accounts by role" actions={<Link className="card-link" to="/admin/users">Users & roles</Link>}>
              <ul className="plain mt-12">
                {Object.entries(ROLE_LABELS).map(([role, label]) => (
                  <li className="list-row" key={role}><span className="grow">{label}</span><b>{s.users[role] ?? 0}</b></li>
                ))}
                <li className="list-row"><span className="grow">Deactivated</span><b>{s.users.deactivated}</b></li>
              </ul>
            </Card>
            <Card title="Bookings by status" subtitle={`Playing dates ${s.from} to ${s.to}`}>
              <ul className="plain mt-12">
                {Object.keys(STATUS.booking).map((st) => (
                  <li className="list-row" key={st}><span className="grow"><StatusBadge kind="booking" status={st} /></span><b>{s.bookings[st] ?? 0}</b></li>
                ))}
              </ul>
            </Card>
            <AccountCard />
          </div>

          <div className="dash-grid dash-grid-2">
            <Card title="Most-booked facilities" subtitle="Confirmed bookings in the period" actions={<Link className="card-link" to="/admin/facilities">All facilities</Link>}>
              {!s.top_facilities.length
                ? <p className="muted small mt-12">No confirmed bookings in this period yet.</p>
                : <ol className="plain mt-12">
                    {s.top_facilities.map((f, i) => (
                      <li className="list-row" key={f.facility_id}><span className="rank" aria-hidden="true">{i + 1}</span><span className="grow">{f.name}</span><b>{f.bookings}</b></li>
                    ))}
                  </ol>}
            </Card>
            <Card title="Peak booking hours" subtitle="All facilities, confirmed bookings by start time">
              <div className="mt-12"><PeakHoursChart data={s.peak} height={200} /></div>
              <p className="small">Busiest: <b>{peakSentence(s.peak)}</b></p>
            </Card>
          </div>

          <Card className="mt-16" title="External services" subtitle="Whether each service is set up on this server. Every feature keeps working without it.">
            <ul className="plain mt-12 service-list">
              {SERVICES.map(([k, name, provider]) => (
                <li className="list-row" key={k}>
                  <span className="grow"><b>{name}</b><span className="muted xsmall"> · {provider}</span></span>
                  {s.services[k] ? <Badge tone="ok" dot>Set up</Badge> : <Badge tone="mute" dot>Not set up</Badge>}
                </li>
              ))}
            </ul>
          </Card>
        </>}
      </AsyncContent>
    </AppLayout>
  )
}
