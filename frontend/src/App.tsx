import { useCallback, useEffect, useState } from 'react'
import { api, SignedOutError, type Me } from './api'
import { CodeIcon, LogoutIcon, RepoIcon, UserIcon } from './icons'
import { Consent } from './pages/Consent'
import { MyData } from './pages/MyData'
import { Repositories } from './pages/Repositories'
import { SignIn } from './pages/SignIn'

type Page = 'repositories' | 'data'

/**
 * Which screen shows follows from the signed-in state: sign in, then consent, then the student area.
 * ponytail: page state, not URLs; add a router when the dashboards arrive (Sprint 5).
 */
export default function App() {
  const [me, setMe] = useState<Me | null | undefined>(undefined) // undefined = loading, null = signed out
  const [page, setPage] = useState<Page>('repositories')
  const [loadError, setLoadError] = useState(false)

  const loadMe = useCallback(() => {
    api<Me>('/api/me')
      .then(setMe)
      .catch((e) => (e instanceof SignedOutError ? setMe(null) : setLoadError(true)))
  }, [])

  useEffect(loadMe, [loadMe])

  async function signOut() {
    await api('/api/logout', { method: 'POST' }).catch(() => undefined)
    setMe(null)
  }

  if (loadError) {
    return <p role="alert" style={{ padding: 32 }}>CodeTutor is not reachable right now. Please try again shortly.</p>
  }
  if (me === undefined) return <p style={{ padding: 32 }} className="muted">Loading…</p>
  if (me === null) return <SignIn onSignedIn={loadMe} />
  if (!me.consentGiven) return <Consent me={me} onAgreed={setMe} onSignOut={() => void signOut()} />

  const initials = me.displayName.split(/\s+/).map((w) => w[0]).join('').slice(0, 2).toUpperCase()
  const nav: { id: Page; label: string; icon: React.ReactNode }[] = [
    { id: 'repositories', label: 'Repositories', icon: <RepoIcon /> },
    { id: 'data', label: 'My data & consent', icon: <UserIcon /> },
  ]

  return (
    <div className="shell">
      <nav className="sidebar" aria-label="Student navigation">
        <div className="brand">
          <span className="brand-mark"><CodeIcon size={18} /></span>
          <span className="brand-name">CodeTutor</span>
        </div>
        <div className="nav">
          {nav.map((n) => (
            <button key={n.id} type="button" aria-current={page === n.id ? 'page' : undefined} onClick={() => setPage(n.id)}>
              {n.icon}{n.label}
            </button>
          ))}
        </div>
        <div className="user-card">
          <span className="avatar" aria-hidden="true">{initials}</span>
          <span style={{ minWidth: 0 }}>
            <span className="name" style={{ display: 'block' }}>{me.displayName}</span>
            <span className="role">Student</span>
          </span>
          <button type="button" className="icon-btn" aria-label="Sign out" onClick={() => void signOut()}>
            <LogoutIcon size={18} />
          </button>
        </div>
      </nav>
      <main className="main">
        {page === 'repositories' ? <Repositories me={me} /> : <MyData me={me} onWithdrawn={() => setMe(null)} />}
      </main>
    </div>
  )
}
