import { useState, type FormEvent } from 'react'
import { api, ApiError, logIn, signInError } from '../api'
import { AlertIcon, CodeIcon, GitHubIcon, GoogleIcon, ShieldIcon } from '../icons'
import './SignIn.css'

const points = [
  'Feedback on every push, in plain language',
  'Track five skills across your commits',
  'Read-only access: your code is never changed or run',
]

const MIN_PASSWORD = 10 // the backend checks it too (RegistrationController)

interface Props {
  onSignedIn: () => void
}

/** Log in or register with email and password, or continue with Google or GitHub. */
export function SignIn({ onSignedIn }: Props) {
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [error, setError] = useState<string | null>(signInError)
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const email = String(form.get('email'))
    const password = String(form.get('password'))
    setBusy(true)
    setError(null)
    try {
      if (mode === 'register') {
        await api('/api/register', {
          method: 'POST',
          body: JSON.stringify({ displayName: String(form.get('displayName')), email, password }),
        })
      } else {
        await logIn(email, password)
      }
      window.history.replaceState(null, '', '/')
      onSignedIn()
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'CodeTutor is not reachable right now. Please try again shortly.')
      setBusy(false)
    }
  }

  function switchTo(next: 'login' | 'register') {
    setMode(next)
    setError(null)
  }

  const registering = mode === 'register'

  return (
    <div className="signin">
      <section className="signin-intro" aria-label="About CodeTutor">
        <div className="brand">
          <span className="brand-mark"><CodeIcon size={18} /></span>
          <span className="brand-name">CodeTutor</span>
        </div>
        <div className="signin-pitch">
          <h1>Learn from every push</h1>
          <p>CodeTutor reviews the code you already write for your coursework and explains how to improve it.</p>
          <ul>
            {points.map((p) => <li key={p}>{p}</li>)}
          </ul>
        </div>
        <p className="signin-foot">Final-year research project · Kingston University at ESOFT Metro Campus</p>
      </section>

      <main className="signin-panel">
        <div className="card signin-card">
          <h2>{registering ? 'Create your account' : 'Log in'}</h2>
          {error && <div className="notice notice-error" role="alert"><AlertIcon />{error}</div>}

          <form className="signin-form" onSubmit={(e) => void submit(e)}>
            {registering && (
              <label>
                Your name
                <input name="displayName" autoComplete="name" required maxLength={100} />
              </label>
            )}
            <label>
              Email
              <input name="email" type="email" autoComplete="email" required maxLength={254} />
            </label>
            <label>
              Password
              <input name="password" type="password" required
                autoComplete={registering ? 'new-password' : 'current-password'}
                minLength={registering ? MIN_PASSWORD : undefined} maxLength={72}
                aria-describedby={registering ? 'password-hint' : undefined} />
              {registering && <span id="password-hint" className="hint">At least {MIN_PASSWORD} characters.</span>}
            </label>
            <button type="submit" className="btn btn-primary" disabled={busy}>
              {busy ? 'Please wait…' : registering ? 'Create account' : 'Log in'}
            </button>
          </form>

          <p className="muted signin-switch">
            {registering ? 'Already have an account? ' : 'New to CodeTutor? '}
            <button type="button" className="link-btn" onClick={() => switchTo(registering ? 'login' : 'register')}>
              {registering ? 'Log in' : 'Create an account'}
            </button>
          </p>

          <div className="signin-or" role="separator"><span>or</span></div>

          <a className="btn btn-secondary signin-provider" href="/oauth2/authorization/google">
            <GoogleIcon /> Continue with Google
          </a>
          <a className="btn btn-secondary signin-provider" href="/oauth2/authorization/github">
            <GitHubIcon /> Continue with GitHub
          </a>
          <div className="notice">
            <ShieldIcon />
            <span>CodeTutor never sees your Google or GitHub password. You can connect GitHub later, after you sign in.</span>
          </div>
        </div>
      </main>
    </div>
  )
}
