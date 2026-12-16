import { ConnectionBadge } from '../components/ConnectionBadge'
import { MeasurementsLog, RegistrationsLog } from '../components/dashboard/ActivityLog'
import { DeviceMonitor } from '../components/dashboard/DeviceMonitor'
import { MiniLeaderboard } from '../components/dashboard/MiniLeaderboard'
import { SystemStatePanel } from '../components/dashboard/SystemStatePanel'
import { TakeoverPanel } from '../components/dashboard/TakeoverPanel'
import { UsersTab } from '../components/dashboard/UsersTab'
import { SignupPanel } from '../components/SignupPanel'
import { useActivity } from '../hooks/useActivity'
import type { LiveFeed } from '../hooks/useLiveFeed'
import { navigate } from '../router'
import '@fontsource/poppins/400.css'
import '@fontsource/poppins/500.css'
import '@fontsource/poppins/600.css'
import '@fontsource/poppins/700.css'
import '@fontsource/poppins/800.css'
import '../styles/dashboard.css'

/**
 * Postazione dell'operatore, due tab:
 * - Monitor: registrazione card, stato del sistema e degli Arduino, annuncio TV, log, classifica compatta
 * - Utenti: modifica ed eliminazione degli utenti, reset
 */
export function DashboardPage({ feed, tab }: { feed: LiveFeed; tab: 'monitor' | 'users' }) {
  const activity = useActivity(feed)

  return (
    <div className="dash">
      <header className="dash__bar">
        <h1>
          Partybox <span>dashboard</span>
        </h1>
        <nav className="tabs" aria-label="Sezioni">
          <TabLink to="/dashboard" active={tab === 'monitor'}>
            Monitor
          </TabLink>
          <TabLink to="/dashboard/users" active={tab === 'users'}>
            Utenti
          </TabLink>
        </nav>
        <ConnectionBadge connection={feed.connection} retryIn={feed.retryIn} />
      </header>

      {activity.error && <p className="banner banner--warn dash__alert">Storico non disponibile: {activity.error}</p>}

      {tab === 'users' ? (
        <main className="dash__page">
          <UsersTab feed={feed} />
        </main>
      ) : (
        <main className="dash__grid">
          <div className="dash__col">
            <SignupPanel systemState={feed.status?.state} readerOffline={feed.devices != null && !feed.devices.nfc.online} />
            <DeviceMonitor
              devices={feed.devices}
              status={feed.status}
              measuring={feed.measuring}
              lastNfcEvent={activity.lastNfcEvent}
              lastSensorEvent={activity.lastSensorEvent}
            />
          </div>
          <div className="dash__col dash__col--logs">
            <MeasurementsLog items={activity.measurements} entries={feed.entries} />
            <RegistrationsLog items={activity.registrations} />
          </div>
          <div className="dash__col">
            <SystemStatePanel
              status={feed.status}
              devices={feed.devices}
              measuring={feed.measuring}
              connection={feed.connection}
            />
            <TakeoverPanel enabled={feed.connection === 'open' ? feed.takeoverEnabled : null} />
            <MiniLeaderboard entries={feed.entries} highlightUserId={feed.lastResultUserId} />
          </div>
        </main>
      )}
    </div>
  )
}

function TabLink({ to, active, children }: { to: '/dashboard' | '/dashboard/users'; active: boolean; children: string }) {
  return (
    <a
      href={to}
      className={`tabs__item${active ? ' is-active' : ''}`}
      aria-current={active ? 'page' : undefined}
      onClick={(e) => {
        e.preventDefault()
        navigate(to)
      }}
    >
      {children}
    </a>
  )
}

