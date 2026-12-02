import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { REPO_ID, SNAP_NEW } from '../../test/fixtures'
import { server } from '../../test/server'
import { renderPage } from '../../test/utils'
import EmailSarifButton, { parseRecipients } from './EmailSarifButton'

const EMAIL = `/api/v1/repositories/${REPO_ID}/snapshots/${SNAP_NEW}/findings/export/email`

const featuresOn = () =>
  server.use(http.get('/api/v1/features', () => HttpResponse.json({ sarifEmail: { enabled: true, maxRecipients: 3 } })))

const renderButton = () =>
  renderPage(<EmailSarifButton repositoryId={REPO_ID} snapshotId={SNAP_NEW} filters={{ severity: 'HIGH', owasp: 'A07', page: 4 }} />)

describe('EmailSarifButton', () => {
  it('is not shown when the server has emailing switched off', async () => {
    renderButton()
    // the features answer arrives asynchronously; give it the chance to (wrongly) show the button
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(screen.queryByRole('button', { name: 'Email SARIF' })).not.toBeInTheDocument()
  })

  it('sends the recipients and note with the current filters (never the page) and reports success', async () => {
    featuresOn()
    let url = ''
    let body: unknown
    server.use(
      http.post(EMAIL, async ({ request }) => {
        url = request.url
        body = await request.json()
        return HttpResponse.json({ recipients: ['brahma@gmail.com', 'saksham@gmail.com'], findingCount: 12, fileName: 'acme-shop-a1a1a1a.sarif', messageId: 'm1' })
      }),
    )
    renderButton()

    await userEvent.click(await screen.findByRole('button', { name: 'Email SARIF' }))
    expect(screen.getByRole('dialog', { name: 'Email SARIF report' })).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Send to'), 'brahma@gmail.com; saksham@gmail.com')
    await userEvent.type(screen.getByLabelText(/Note/), 'Please review')
    await userEvent.click(screen.getByRole('button', { name: 'Send report' }))

    expect(await screen.findByText(/Sent to brahma@gmail.com, saksham@gmail.com/)).toBeInTheDocument()
    expect(screen.getByText(/acme-shop-a1a1a1a.sarif with 12 findings is attached/)).toBeInTheDocument()
    const query = new URL(url).searchParams
    expect(query.get('severity')).toBe('HIGH')
    expect(query.get('owasp')).toBe('A07')
    expect(query.has('page')).toBe(false)
    expect(body).toEqual({ to: ['brahma@gmail.com', 'saksham@gmail.com'], note: 'Please review' })
  })

  it("shows the server's reason when a recipient is not approved, and lets the user fix it", async () => {
    featuresOn()
    server.use(
      http.post(EMAIL, () =>
        HttpResponse.json(
          { status: 400, detail: 'Reports can only be emailed to approved recipients. Not approved: stranger@gmail.com.' },
          { status: 400 },
        ),
      ),
    )
    renderButton()

    await userEvent.click(await screen.findByRole('button', { name: 'Email SARIF' }))
    await userEvent.type(screen.getByLabelText('Send to'), 'stranger@gmail.com')
    await userEvent.click(screen.getByRole('button', { name: 'Send report' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Not approved: stranger@gmail.com')
    expect(screen.getByLabelText('Send to')).toHaveValue('stranger@gmail.com')
    expect(screen.getByRole('button', { name: 'Send report' })).toBeEnabled()
  })

  it('cannot be sent with no recipients or more than the allowed number', async () => {
    featuresOn()
    renderButton()

    await userEvent.click(await screen.findByRole('button', { name: 'Email SARIF' }))
    expect(screen.getByRole('button', { name: 'Send report' })).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Send to'), 'a@b.co c@d.co e@f.co g@h.co')
    expect(screen.getByText('At most 3 recipients.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Send report' })).toBeDisabled()
    await waitFor(() => expect(screen.getByLabelText('Send to')).toBeInTheDocument())
  })

  it('splits recipients on commas, semicolons and whitespace', () => {
    expect(parseRecipients(' a@b.co,c@d.co;\n e@f.co  ')).toEqual(['a@b.co', 'c@d.co', 'e@f.co'])
    expect(parseRecipients('  ')).toEqual([])
  })
})
