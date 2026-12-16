import { useEffect } from 'react'
import { useFullscreenKey } from './hooks/useFullscreen'
import { useLiveFeed } from './hooks/useLiveFeed'
import { DashboardPage } from './pages/DashboardPage'
import { LeaderboardPage } from './pages/LeaderboardPage'
import { PresentationPage } from './pages/PresentationPage'
import { navigate, useRoute } from './router'

/**
 * Due schermate sullo stesso feed live:
 * - `/leaderboard` per il TV sopra il DJ
 * - `/dashboard` per il portatile dell'operatore
 * più `/presentation`, sfondo statico per presentare il progetto (non usa il feed).
 * Su ogni pagina il tasto F mette o toglie lo schermo intero.
 */
export default function App() {
  const route = useRoute()
  const feed = useLiveFeed()
  useFullscreenKey()

  useEffect(() => {
    document.title = TITLES[route]
  }, [route])

  if (route === '/leaderboard') return <LeaderboardPage feed={feed} />
  if (route === '/presentation') return <PresentationPage />
  if (route === '/dashboard' || route === '/dashboard/users') {
    return <DashboardPage feed={feed} tab={route === '/dashboard/users' ? 'users' : 'monitor'} />
  }
  return <Home />
}

const TITLES = {
  '/leaderboard': 'Partybox — Classifica',
  '/dashboard': 'Partybox — Dashboard',
  '/dashboard/users': 'Partybox — Utenti',
  '/presentation': 'PartyBox',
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
        <a href="/presentation" onClick={(e) => (e.preventDefault(), navigate('/presentation'))}>
          <strong>Presentazione</strong>
          <span>Sfondo per presentare il progetto</span>
        </a>
      </nav>
    </main>
  )
}
