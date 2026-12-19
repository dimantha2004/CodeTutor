import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, GITHUB_APP_INSTALL_URL, signInError, type AvailableRepo, type ConnectedRepo, type Me } from '../api'
import { AlertIcon, ExternalIcon, GitHubIcon, ShieldIcon } from '../icons'

const status = {
  ANALYSED: { label: 'Up to date', chip: 'chip-ok' },
  PENDING: { label: 'Analysing', chip: 'chip-busy' },
  FAILED: { label: 'Analysis failed', chip: 'chip-failed' },
} as const

function when(iso: string | null): string {
  return iso ? new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : '—'
}

interface Props {
  me: Me
}

export function Repositories({ me }: Props) {
  const [connected, setConnected] = useState<ConnectedRepo[] | null>(null)
  const [available, setAvailable] = useState<AvailableRepo[] | null>(null)
  // No GitHub token in this session (signed in by password or Google, or it expired): offer to connect.
  const [needsGitHub, setNeedsGitHub] = useState(!me.githubConnected)
  const [error, setError] = useState<string | null>(signInError)
  const [busyId, setBusyId] = useState<number | null>(null)
  const [confirmId, setConfirmId] = useState<number | null>(null)

  const load = useCallback(async () => {
    try {
      setConnected(await api<ConnectedRepo[]>('/api/repositories'))
      if (!me.githubConnected) return
      try {
        setAvailable(await api<AvailableRepo[]>('/api/repositories/available'))
        setNeedsGitHub(false)
      } catch (e) {
        if (!(e instanceof ApiError && e.status === 409)) throw e
        setNeedsGitHub(true)
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not load your repositories.')
    }
  }, [me.githubConnected])

  useEffect(() => {
    // A GitHub error (e.g. account connected elsewhere) is shown once, then the address is cleaned up.
    if (window.location.search) window.history.replaceState(null, '', '/')
    void load()
  }, [load])

  // While an analysis is running, check again every 5 seconds.
  const analysing = connected?.some((r) => r.latestStatus === 'PENDING') ?? false
  useEffect(() => {
    if (!analysing) return
    const timer = window.setInterval(() => void load(), 5000)
    return () => window.clearInterval(timer)
  }, [analysing, load])

  async function connect(repo: AvailableRepo) {
    setBusyId(repo.githubRepoId)
    try {
      await api('/api/repositories', { method: 'POST', body: JSON.stringify({ githubRepoId: repo.githubRepoId }) })
      await load()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not connect the repository.')
    } finally {
      setBusyId(null)
    }
  }

  async function disconnect(repo: ConnectedRepo) {
    setBusyId(repo.id)
    try {
      await api(`/api/repositories/${repo.id}`, { method: 'DELETE' })
      setConfirmId(null)
      await load()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not disconnect the repository.')
    } finally {
      setBusyId(null)
    }
  }

  const notConnected = available?.filter((r) => !r.connected) ?? []

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Repositories</h1>
          <p>CodeTutor analyses your connected repositories every time you push.</p>
        </div>
        {!needsGitHub && (
          <a className="btn btn-secondary" href={GITHUB_APP_INSTALL_URL} target="_blank" rel="noreferrer">
            Choose repositories on GitHub <ExternalIcon size={18} />
          </a>
        )}
      </div>

      <div className="notice">
        <ShieldIcon />
        <span><strong>Read-only and safe.</strong> CodeTutor can read your code but never change it, and your code is never run.</span>
      </div>

      {error && <div className="notice notice-error" role="alert"><AlertIcon />{error}</div>}

      <section className="card">
        <div className="section-head"><h2>Connected</h2></div>
        {connected === null ? (
          <p className="empty">Loading…</p>
        ) : connected.length === 0 ? (
          <p className="empty">No repositories connected yet. Connect one below.</p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th scope="col">Repository</th>
                  <th scope="col">Status</th>
                  <th scope="col" className="num">Lines of code</th>
                  <th scope="col">Last analysed</th>
                  <th scope="col"><span className="visually-hidden">Actions</span></th>
                </tr>
              </thead>
              <tbody>
                {connected.map((r) => {
                  const s = r.latestStatus ? status[r.latestStatus] : { label: 'No commits yet', chip: 'chip-none' }
                  return (
                    <tr key={r.id}>
                      <th scope="row" className="mono">{r.fullName}</th>
                      <td><span className={`chip ${s.chip}`}>{s.label}</span></td>
                      <td className="num">{r.linesOfCode?.toLocaleString() ?? '—'}</td>
                      <td>{when(r.latestAnalysedAt)}</td>
                      <td className="num">
                        {confirmId === r.id ? (
                          <span className="row-actions">
                            <button type="button" className="btn btn-small btn-secondary" onClick={() => setConfirmId(null)}>Keep</button>
                            <button type="button" className="btn btn-small btn-danger" disabled={busyId === r.id} onClick={() => void disconnect(r)}>
                              Disconnect and delete its analysis
                            </button>
                          </span>
                        ) : (
                          <button type="button" className="btn btn-small btn-secondary" onClick={() => setConfirmId(r.id)}>Disconnect</button>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {needsGitHub ? (
        <section className="card connect-github">
          <h2>{me.githubConnected ? 'Reconnect GitHub' : 'Connect your GitHub account'}</h2>
          <p className="muted">
            {me.githubConnected
              ? `Connected as @${me.githubLogin ?? 'unknown'}. Sign in to GitHub again to see the repositories you can connect.`
              : 'CodeTutor reads your coursework repositories from GitHub. Connect your account, then choose which repositories it may read.'}
          </p>
          <a className="btn btn-primary" href="/oauth2/authorization/github">
            <GitHubIcon /> {me.githubConnected ? 'Reconnect GitHub' : 'Connect GitHub'}
          </a>
        </section>
      ) : (
      <section className="card">
        <div className="section-head">
          <h2>Available to connect</h2>
          <span className="muted">Repositories you have given CodeTutor access to on GitHub</span>
        </div>
        {available === null ? (
          <p className="empty">Loading…</p>
        ) : notConnected.length === 0 ? (
          <p className="empty">
            Nothing new to connect. Use <strong>Choose repositories on GitHub</strong> to give CodeTutor access to another repository, then come back here.
          </p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th scope="col">Repository</th>
                  <th scope="col">Language</th>
                  <th scope="col"><span className="visually-hidden">Actions</span></th>
                </tr>
              </thead>
              <tbody>
                {notConnected.map((r) => (
                  <tr key={r.githubRepoId}>
                    <th scope="row" className="mono">{r.fullName}</th>
                    <td>{r.language ?? '—'}</td>
                    <td className="num">
                      <button type="button" className="btn btn-small btn-accent" disabled={busyId === r.githubRepoId} onClick={() => void connect(r)}>
                        {busyId === r.githubRepoId ? 'Connecting…' : 'Connect'}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      )}
    </>
  )
}
