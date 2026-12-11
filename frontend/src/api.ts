/** Calls the CodeTutor REST API with the session cookie and the CSRF token Spring Security sets. */

export class SignedOutError extends Error {}

export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

function csrfToken(): string {
  const cookie = document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))
  return cookie ? decodeURIComponent(cookie.slice('XSRF-TOKEN='.length)) : ''
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const write = init.method !== undefined && init.method !== 'GET'
  const response = await fetch(path, {
    ...init,
    headers: {
      ...(init.body ? { 'Content-Type': 'application/json' } : {}),
      ...(write ? { 'X-XSRF-TOKEN': csrfToken() } : {}),
      ...init.headers,
    },
  })
  if (response.status === 401) throw new SignedOutError()
  if (!response.ok) {
    let message = `Request failed (${response.status})`
    try {
      message = ((await response.json()) as { message?: string }).message || message
    } catch {
      // not JSON: keep the generic message
    }
    throw new ApiError(response.status, message)
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

export interface Me {
  displayName: string
  role: 'STUDENT' | 'LECTURER'
  consentGiven: boolean
  infoSheetVersion: string
}

export interface ConnectedRepo {
  id: number
  fullName: string
  connectedAt: string
  latestStatus: 'PENDING' | 'ANALYSED' | 'FAILED' | null
  latestAnalysedAt: string | null
  linesOfCode: number | null
}

export interface AvailableRepo {
  githubRepoId: number
  fullName: string
  language: string | null
  connected: boolean
}

/** Where a student chooses which repositories the read-only CodeTutor GitHub App may see. */
export const GITHUB_APP_INSTALL_URL = `https://github.com/apps/${
  import.meta.env.VITE_GITHUB_APP_SLUG ?? 'codetutor-dev'
}/installations/new`
