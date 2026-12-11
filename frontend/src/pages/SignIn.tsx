import { CodeIcon, GitHubIcon, ShieldIcon } from '../icons'
import './SignIn.css'

const points = [
  'Feedback on every push, in plain language',
  'Track five skills across your commits',
  'Read-only access: your code is never changed or run',
]

export function SignIn() {
  const failed = new URLSearchParams(window.location.search).has('error')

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
          <h2>Sign in</h2>
          <p className="muted">Students sign in with their GitHub account.</p>
          {failed && (
            <div className="notice notice-error" role="alert">
              GitHub sign-in did not complete. Please try again.
            </div>
          )}
          <a className="btn btn-primary signin-github" href="/oauth2/authorization/github">
            <GitHubIcon /> Continue with GitHub
          </a>
          <div className="notice">
            <ShieldIcon />
            <span>CodeTutor never sees your GitHub password. It asks only for read access to the repositories you choose.</span>
          </div>
        </div>
      </main>
    </div>
  )
}
