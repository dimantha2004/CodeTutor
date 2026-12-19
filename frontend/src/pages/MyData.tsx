import { useState } from 'react'
import { api, GITHUB_APP_INSTALL_URL, type Me } from '../api'
import { AlertIcon } from '../icons'

interface Props {
  me: Me
  onWithdrawn: () => void
}

export function MyData({ me, onWithdrawn }: Props) {
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function withdraw() {
    setBusy(true)
    try {
      await api('/api/consent/withdraw', { method: 'POST' })
      onWithdrawn()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not withdraw.')
      setBusy(false)
    }
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>My data and consent</h1>
          <p>You agreed to the participant information sheet, version {me.infoSheetVersion}.</p>
        </div>
      </div>

      <section className="card" style={{ padding: 24, display: 'flex', flexDirection: 'column', gap: 14 }}>
        <h2>Your account</h2>
        <dl className="account-list">
          <dt>Name</dt>
          <dd>{me.displayName}</dd>
          <dt>Email</dt>
          <dd>{me.email ?? 'Not stored'}</dd>
          <dt>GitHub</dt>
          <dd>{me.githubConnected ? `Connected as @${me.githubLogin ?? 'unknown'}` : 'Not connected'}</dd>
        </dl>
        <p className="muted">
          CodeTutor stores your password only as a one-way hash, and never sees your Google or GitHub password.
        </p>
      </section>

      <section className="card" style={{ padding: 24, display: 'flex', flexDirection: 'column', gap: 14 }}>
        <h2>Withdraw from the study</h2>
        <p className="muted">
          You can withdraw at any time, without giving a reason, and it does not affect your marks. Withdrawing deletes
          your account and everything CodeTutor stored about you: connected repositories, analysed commits, issues and
          scores. It cannot be undone.
        </p>
        <p className="muted">
          To also remove CodeTutor's read access on GitHub, uninstall the app from{' '}
          <a href={GITHUB_APP_INSTALL_URL} target="_blank" rel="noreferrer">your GitHub app settings</a>.
        </p>
        {error && <div className="notice notice-error" role="alert"><AlertIcon />{error}</div>}
        <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap' }}>
          {confirming ? (
            <>
              <button type="button" className="btn btn-secondary" onClick={() => setConfirming(false)}>Cancel</button>
              <button type="button" className="btn btn-danger" disabled={busy} onClick={() => void withdraw()}>
                {busy ? 'Deleting…' : 'Yes, withdraw and delete my data'}
              </button>
            </>
          ) : (
            <button type="button" className="btn btn-danger" onClick={() => setConfirming(true)}>Withdraw and delete my data</button>
          )}
        </div>
      </section>
    </>
  )
}
