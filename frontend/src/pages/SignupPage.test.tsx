import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, Route, Routes } from 'react-router'
import { describe, expect, it } from 'vitest'
import { ThemeProvider } from '../lib/theme'
import { server } from '../test/server'
import { LocationDisplay, makeQueryClient } from '../test/utils'
import SignupPage from './SignupPage'

function session(registrationOpen: boolean) {
  server.use(
    http.get('/api/v1/auth/session', () =>
      HttpResponse.json({ authRequired: true, authenticated: false, registrationOpen }),
    ),
  )
}

function renderSignup() {
  return render(
    <ThemeProvider>
      <QueryClientProvider client={makeQueryClient()}>
        <MemoryRouter initialEntries={['/signup']}>
          <Routes>
            <Route path="/signup" element={<SignupPage />} />
            <Route path="*" element={<p>the app</p>} />
          </Routes>
          <LocationDisplay />
        </MemoryRouter>
      </QueryClientProvider>
    </ThemeProvider>,
  )
}

async function fill(user: ReturnType<typeof userEvent.setup>, password = 'a-long-password') {
  await user.type(await screen.findByLabelText('Username'), 'carol')
  await user.type(screen.getByLabelText('Password'), password)
  await user.type(screen.getByLabelText('Invite code'), 'let-me-in')
}

describe('SignupPage', () => {
  it('says sign-up is closed when the server has no invite code', async () => {
    session(false)
    renderSignup()
    expect(await screen.findByRole('heading', { name: 'Sign-up is closed' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Invite code')).not.toBeInTheDocument()
  })

  it('creates the account, sending username, password and invite code, and lands in the app', async () => {
    session(true)
    let body: unknown
    server.use(
      http.post('/api/v1/auth/register', async ({ request }) => {
        body = await request.json()
        return HttpResponse.json({ authRequired: true, authenticated: true, username: 'carol' })
      }),
    )
    const user = userEvent.setup()
    renderSignup()
    await fill(user)
    await user.click(screen.getByRole('button', { name: 'Create account' }))

    await waitFor(() => expect(screen.getByText('the app')).toBeInTheDocument())
    expect(body).toEqual({ username: 'carol', password: 'a-long-password', inviteCode: 'let-me-in' })
  })

  it('rejects a short password without calling the server', async () => {
    session(true)
    const user = userEvent.setup()
    renderSignup()
    await fill(user, 'short')
    await user.click(screen.getByRole('button', { name: 'Create account' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('at least 10 characters')
  })

  it('shows the server message for a taken username', async () => {
    session(true)
    server.use(
      http.post('/api/v1/auth/register', () =>
        HttpResponse.json({ status: 409, detail: 'That username is already taken.' }, { status: 409 }),
      ),
    )
    const user = userEvent.setup()
    renderSignup()
    await fill(user)
    await user.click(screen.getByRole('button', { name: 'Create account' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('That username is already taken.')
  })
})
