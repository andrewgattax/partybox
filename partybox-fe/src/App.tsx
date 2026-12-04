import { useEffect } from 'react'
import { useLiveFeed } from './hooks/useLiveFeed'
import { DashboardPage } from './pages/DashboardPage'
import { LeaderboardPage } from './pages/LeaderboardPage'
import { navigate, useRoute } from './router'

/**
 * Due schermate sullo stesso feed live:
 * - `/leaderboard` per il TV sopra il DJ
 * - `/dashboard` per il portatile dell'operatore
 */
export default function App() {
  const route = useRoute()
  const feed = useLiveFeed()

  useEffect(() => {
    document.title = TITLES[route]
  }, [route])

  if (route === '/leaderboard') return <LeaderboardPage feed={feed} />
  if (route === '/dashboard' || route === '/dashboard/users') {
    return <DashboardPage feed={feed} tab={route === '/dashboard/users' ? 'users' : 'monitor'} />
  }
  return <Home />
}

const TITLES = {
  '/leaderboard': 'Partybox — Classifica',
  '/dashboard': 'Partybox — Dashboard',
  '/dashboard/users': 'Partybox — Utenti',
  '/': 'Partybox',
} as const

function Home() {
  return (
    <main className="home">
      <h1>Partybox</h1>
      <nav>
        <a href="/leaderboard" onClick={(e) => (e.preventDefault(), navigate('/leaderboard'))}>
          <strong>Classifica</strong>
          <span>Schermo TV sopra il DJ</span>
        </a>
        <a href="/dashboard" onClick={(e) => (e.preventDefault(), navigate('/dashboard'))}>
          <strong>Dashboard</strong>
          <span>Postazione operatore: registrazioni e dispositivi</span>
        </a>
      </nav>
    </main>
  )
}
