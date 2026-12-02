import { useId, useRef, useState, type FormEvent } from 'react'
import { Link, Navigate, useSearchParams } from 'react-router'
import { ApiError } from '../api/client'
import ThemeToggle from '../components/layout/ThemeToggle'
import { Button, Icon } from '../components/ui'
import { useRegister, useSession } from '../hooks/useSession'
import { safeNext } from '../lib/safeNext'

const GENERIC_ERROR = 'Could not create the account right now. Try again in a moment.'
const MIN_PASSWORD = 10

/**
 * The sign-up screen (`/signup`), outside the app shell. Needs the invite code the operator shares. The server's
 * own message is shown for problems the user can fix (username taken or malformed, password too short, wrong
 * code); anything else shows a generic message.
 */
export default function SignupPage() {
  const session = useSession()
  const register = useRegister()
  const [params] = useSearchParams()
  const userId = useId()
  const passwordId = useId()
  const codeId = useId()
  const errorId = useId()
  const codeRef = useRef<HTMLInputElement>(null)
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [inviteCode, setInviteCode] = useState('')
  const [reveal, setReveal] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const next = safeNext(params.get('next'))

  if (session.loading) {
    return (
      <div role="status" className="grid min-h-screen place-items-center bg-canvas text-fg-2">
        <span>Loading…</span>
      </div>
    )
  }
  if (!session.authRequired || session.authenticated) {
    return <Navigate to={next} replace />
  }
  if (!session.registrationOpen) {
    return (
      <div className="grid min-h-screen place-items-center bg-canvas p-4 text-fg">
        <div className="w-full max-w-[400px] space-y-3 rounded-xl border border-line bg-surface p-6">
          <h1 className="text-headline-lg font-semibold tracking-tight">Sign-up is closed</h1>
          <p className="text-body-md text-fg-2">This server does not accept new accounts. Ask its operator for an invite.</p>
          <Link to="/login" className="text-primary-text underline">
            Back to sign in
          </Link>
        </div>
      </div>
    )
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    if (register.isPending) return
    if (!username.trim() || !password || !inviteCode.trim()) {
      setError('Fill in every field.')
      return
    }
    if (password.length < MIN_PASSWORD) {
      setError(`Password must be at least ${MIN_PASSWORD} characters.`)
      return
    }
    setError(null)
    register.mutate(
      { username: username.trim(), password, inviteCode: inviteCode.trim() },
      {
        onError: (failure) => {
          setPassword('')
          if (failure instanceof ApiError && failure.status === 429) {
            const wait = Math.max(1, failure.retryAfterSeconds ?? 60)
            setError(`Too many wrong invite codes. Try again in ${Math.ceil(wait / 60)} minute(s).`)
          } else if (failure instanceof ApiError && [400, 403, 409].includes(failure.status)) {
            setError(failure.message)
            if (failure.status === 403) codeRef.current?.focus()
          } else {
            setError(GENERIC_ERROR)
          }
        },
      },
    )
  }

  const busy = register.isPending
  const field = 'h-9 w-full rounded border border-line-strong bg-canvas px-3 text-body-md'

  return (
    <div className="flex min-h-screen flex-col bg-canvas text-fg">
      <main className="grid flex-1 place-items-center p-4">
        <div className="w-full max-w-[400px]">
          <div className="mb-6 flex items-center justify-center gap-2 font-semibold tracking-tight">
            <Icon name="logo" size={24} className="text-primary-text" />
            <span className="text-headline-lg">RepoIntel</span>
          </div>
          <form onSubmit={submit} noValidate className="space-y-4 rounded-xl border border-line bg-surface p-6" aria-labelledby="signup-title">
            <h1 id="signup-title" className="text-headline-lg font-semibold tracking-tight">
              Create an account
            </h1>

            <div>
              <label htmlFor={userId} className="mb-1 block text-body-md font-medium">
                Username
              </label>
              <input
                id={userId}
                name="username"
                type="text"
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                required
                autoFocus
                readOnly={busy}
                value={username}
                onChange={(event) => setUsername(event.target.value)}
                aria-describedby={error ? errorId : undefined}
                className={field}
              />
              <p className="mt-1 text-body-sm text-muted">3 to 32 letters, digits, dot, underscore or hyphen.</p>
            </div>

            <div>
              <label htmlFor={passwordId} className="mb-1 block text-body-md font-medium">
                Password
              </label>
              <div className="relative">
                <input
                  id={passwordId}
                  name="password"
                  type={reveal ? 'text' : 'password'}
                  autoComplete="new-password"
                  required
                  readOnly={busy}
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                  aria-describedby={error ? errorId : undefined}
                  className={`${field} pl-3 pr-10`}
                />
                <button
                  type="button"
                  aria-label="Show password"
                  aria-pressed={reveal}
                  onClick={() => setReveal((value) => !value)}
                  className="absolute right-1 top-1 inline-flex size-7 items-center justify-center rounded text-fg-2 hover:bg-raised hover:text-fg"
                >
                  <Icon name={reveal ? 'eye-off' : 'eye'} size={16} />
                </button>
              </div>
              <p className="mt-1 text-body-sm text-muted">At least {MIN_PASSWORD} characters.</p>
            </div>

            <div>
              <label htmlFor={codeId} className="mb-1 block text-body-md font-medium">
                Invite code
              </label>
              <input
                id={codeId}
                ref={codeRef}
                name="inviteCode"
                type="text"
                autoComplete="off"
                autoCapitalize="none"
                spellCheck={false}
                required
                readOnly={busy}
                value={inviteCode}
                onChange={(event) => setInviteCode(event.target.value)}
                aria-describedby={error ? errorId : undefined}
                className={field}
              />
            </div>

            <div id={errorId}>
              {error && (
                <p role="alert" className="flex items-start gap-2 text-body-md text-[color:var(--t-failed-fg)]">
                  <Icon name="error" size={16} className="mt-0.5" />
                  {error}
                </p>
              )}
            </div>

            <Button type="submit" variant="primary" busy={busy} className="h-9 w-full">
              {busy ? 'Creating account…' : 'Create account'}
            </Button>

            <p className="text-center text-body-md text-fg-2">
              Already have an account?{' '}
              <Link to="/login" className="text-primary-text underline">
                Sign in
              </Link>
            </p>
          </form>
        </div>
      </main>
      <footer className="flex items-center justify-between gap-2 px-4 py-3 text-body-sm text-muted">
        <span>RepoIntel v{__APP_VERSION__}</span>
        <ThemeToggle />
      </footer>
    </div>
  )
}
