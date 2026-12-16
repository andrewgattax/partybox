import { useEffect, useState } from 'react'

/** Router minimale su History API: le pagine sono poche, niente libreria. */
export type Route = '/leaderboard' | '/dashboard' | '/dashboard/users' | '/presentation' | '/'

const ROUTES: readonly Route[] = ['/leaderboard', '/dashboard', '/dashboard/users', '/presentation']

function current(): Route {
  const path = window.location.pathname.replace(/\/+$/, '') || '/'
  return ROUTES.find((r) => r === path) ?? '/'
}

export function useRoute(): Route {
  const [route, setRoute] = useState<Route>(current)
  useEffect(() => {
    const onPop = () => setRoute(current())
    window.addEventListener('popstate', onPop)
    return () => window.removeEventListener('popstate', onPop)
  }, [])
  return route
}

export function navigate(to: Route) {
  if (window.location.pathname === to) return
  window.history.pushState(null, '', to)
  window.dispatchEvent(new PopStateEvent('popstate'))
}
