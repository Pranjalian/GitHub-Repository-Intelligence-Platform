import { useId, useState } from 'react'
import { ApiError } from '../../api/client'
import { useEmailSarif, useFeatures } from '../../hooks/queries'
import type { FindingFilters } from '../../types/api'
import Button from '../ui/Button'
import { Input } from '../ui/Controls'
import { Drawer } from '../ui/Flow'
import Icon from '../ui/icons'

/** Splits what was typed into addresses: commas, semicolons, spaces and new lines all separate. */
export const parseRecipients = (text: string): string[] => text.split(/[\s,;]+/).filter(Boolean)

/**
 * "Email SARIF": sends the same file as Export SARIF (same filters) to approved recipients, through the server.
 * Shown only when the server has the feature switched on (`GET /api/v1/features`). The server decides who is
 * approved and says so in its error, so the form does not guess.
 */
export default function EmailSarifButton({
  repositoryId,
  snapshotId,
  filters,
}: {
  repositoryId: string
  snapshotId: string
  filters: FindingFilters
}) {
  const features = useFeatures()
  const [open, setOpen] = useState(false)
  const [to, setTo] = useState('')
  const [note, setNote] = useState('')
  const [returnTo, setReturnTo] = useState<HTMLElement | null>(null)
  const noteId = useId()
  const send = useEmailSarif(repositoryId, snapshotId, filters)

  if (!features.data?.sarifEmail.enabled) return null
  const max = features.data.sarifEmail.maxRecipients
  const recipients = parseRecipients(to)
  const tooMany = recipients.length > max

  function close() {
    setOpen(false)
    send.reset()
  }

  return (
    <>
      <button
        type="button"
        onClick={(event) => {
          setReturnTo(event.currentTarget)
          setOpen(true)
        }}
        title="Email the findings matching these filters as a SARIF 2.1.0 attachment."
        className="inline-flex h-8 items-center gap-1.5 rounded border border-line-strong px-3 text-body-md font-medium text-fg hover:bg-raised"
      >
        <Icon name="mail" size={14} />
        Email SARIF
      </button>
      <Drawer open={open} overlay ariaLabel="Email SARIF report" title="Email SARIF report" returnFocusTo={returnTo} onClose={close}>
        {send.isSuccess ? (
          <div className="space-y-3" role="status">
            <p className="flex items-center gap-2 text-body-md text-fg">
              <Icon name="check-circle" size={16} />
              Sent to {send.data.recipients.join(', ')}.
            </p>
            <p className="text-body-sm text-muted">
              {send.data.fileName} with {send.data.findingCount} finding{send.data.findingCount === 1 ? '' : 's'} is attached.
            </p>
            <Button onClick={close}>Close</Button>
          </div>
        ) : (
          <form
            className="space-y-4"
            onSubmit={(event) => {
              event.preventDefault()
              if (recipients.length === 0 || tooMany) return
              send.mutate({ to: recipients, note: note.trim() || undefined })
            }}
          >
            <p className="text-body-sm text-muted">
              Sends the findings that match the current filters as a SARIF file attachment. Only approved addresses are accepted
              (up to {max}).
            </p>
            <label className="block space-y-1 text-body-md text-fg-2">
              <span>Send to</span>
              <Input
                aria-label="Send to"
                type="text"
                inputMode="email"
                autoComplete="off"
                placeholder="name@example.com, another@example.com"
                value={to}
                onChange={(e) => setTo(e.target.value)}
              />
            </label>
            {tooMany && <p className="text-body-sm text-[color:var(--t-failed-fg)]">At most {max} recipients.</p>}
            <div className="space-y-1">
              <label htmlFor={noteId} className="text-body-md text-fg-2">
                Note (optional)
              </label>
              <textarea
                id={noteId}
                rows={3}
                maxLength={1000}
                value={note}
                onChange={(e) => setNote(e.target.value)}
                className="w-full rounded border border-line-strong bg-surface px-2 py-1 text-body-md text-fg"
              />
            </div>
            {send.isError && (
              <p role="alert" className="text-body-md text-[color:var(--t-failed-fg)]">
                {send.error instanceof ApiError ? send.error.message : 'The report could not be emailed.'}
              </p>
            )}
            <div className="flex gap-2">
              <Button type="submit" variant="primary" icon="mail" busy={send.isPending} disabled={recipients.length === 0 || tooMany}>
                {send.isPending ? 'Sending…' : 'Send report'}
              </Button>
              <Button variant="ghost" onClick={close}>
                Cancel
              </Button>
            </div>
          </form>
        )}
      </Drawer>
    </>
  )
}
