import { ConnectionBadge } from './components/ConnectionBadge'
import { Leaderboard } from './components/Leaderboard'
import { Notifications } from './components/Notifications'
import { SignupPanel } from './components/SignupPanel'
import { StatusPanel } from './components/StatusPanel'
import { useLiveFeed } from './hooks/useLiveFeed'

export default function App() {
  const feed = useLiveFeed()

  return (
    <div className="app">
      <header className="topbar">
        <h1 className="brand">
          <span className="brand__mark" aria-hidden>
            ◆
          </span>
          Partybox
        </h1>
        <ConnectionBadge connection={feed.connection} retryIn={feed.retryIn} />
      </header>

      <main className="layout">
        <Leaderboard
          entries={feed.entries}
          generatedAt={feed.generatedAt}
          highlightUserId={feed.lastResultUserId}
          measuringUserId={feed.measuring?.user_id ?? null}
        />
        <aside className="side">
          <StatusPanel status={feed.status} measuring={feed.measuring} />
          <SignupPanel systemState={feed.status?.state} />
        </aside>
      </main>

      <Notifications notices={feed.notices} onDismiss={feed.dismiss} />
    </div>
  )
}
