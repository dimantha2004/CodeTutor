import { useState } from 'react'
import { api, type Me } from '../api'
import { CodeIcon } from '../icons'
import './Consent.css'

/** The participant information sheet points of proposal App. D. */
const sheet = [
  { title: 'What is collected', text: 'The contents and commit history of the repositories you choose to connect. Nothing else from your GitHub account.' },
  { title: 'What is done with it', text: 'Static analysis and skill scores. Small anonymised code fragments are sent to an AI service whose terms exclude using them for training.' },
  { title: 'Who can see the results', text: 'You. Lecturers see only class-level summaries, never your individual code or scores.' },
  { title: 'How it is protected', text: 'Encrypted storage, access limited to the researcher, and deletion of all data at the end of the project.' },
  { title: 'Taking part is voluntary', text: 'It does not affect your marks. You can withdraw at any time without a reason, and your data is then deleted.' },
  { title: 'What you are asked to do', text: 'Use CodeTutor for about three weeks, rate some explanations, complete a short usability questionnaire and a short interview.' },
]

interface Props {
  me: Me
  onAgreed: (me: Me) => void
  onSignOut: () => void
}

export function Consent({ me, onAgreed, onSignOut }: Props) {
  const [readSheet, setReadSheet] = useState(false)
  const [agree, setAgree] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function submit() {
    setBusy(true)
    setError(null)
    try {
      onAgreed(await api<Me>('/api/consent', { method: 'POST' }))
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not record your consent.')
      setBusy(false)
    }
  }

  return (
    <div className="consent">
      <header className="consent-top">
        <div className="brand">
          <span className="brand-mark"><CodeIcon size={18} /></span>
          <span className="brand-name">CodeTutor</span>
        </div>
        <ol className="stepper" aria-label="Getting started">
          <li className="done">Sign in</li>
          <li aria-current="step">Consent</li>
          <li>Connect a repository</li>
        </ol>
      </header>

      <main className="consent-main">
        <div className="page-head">
          <div>
            <h1>Before you start</h1>
            <p>Hi {me.displayName}. Please read how CodeTutor uses your code. Nothing is analysed until you agree.</p>
          </div>
        </div>

        <section className="card consent-sheet" aria-label={`Participant information sheet, version ${me.infoSheetVersion}`}>
          {sheet.map((s) => (
            <div key={s.title}>
              <h2>{s.title}</h2>
              <p>{s.text}</p>
            </div>
          ))}
        </section>

        <section className="card consent-agree">
          <label>
            <input type="checkbox" checked={readSheet} onChange={(e) => setReadSheet(e.target.checked)} />
            <span>I have read and understood the participant information sheet (version {me.infoSheetVersion}).</span>
          </label>
          <label>
            <input type="checkbox" checked={agree} onChange={(e) => setAgree(e.target.checked)} />
            <span>I agree to take part, and for CodeTutor to analyse the repositories I choose to connect.</span>
          </label>
          {error && <div className="notice notice-error" role="alert">{error}</div>}
          <div className="consent-actions">
            <button type="button" className="btn btn-secondary" onClick={onSignOut}>Not now</button>
            <button type="button" className="btn btn-accent" disabled={!readSheet || !agree || busy} onClick={submit}>
              {busy ? 'Saving…' : 'I agree'}
            </button>
          </div>
        </section>
      </main>
    </div>
  )
}
