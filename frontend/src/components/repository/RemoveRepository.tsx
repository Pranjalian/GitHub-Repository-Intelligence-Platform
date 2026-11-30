import { useId, useState } from 'react'
import { useDeleteRepository } from '../../hooks/queries'
import { Button, Input } from '../ui'

/**
 * The dashboard's Remove control for one repository. It opens an inline confirmation that says exactly what is
 * erased and asks for the repository name to be typed, because the removal cannot be undone. Only this
 * platform's own data is erased; nothing on GitHub is touched.
 */
export default function RemoveRepository({ repositoryId, fullName }: { repositoryId: string; fullName: string }) {
  const [open, setOpen] = useState(false)
  const [typed, setTyped] = useState('')
  const remove = useDeleteRepository()
  const titleId = useId()
  const confirmed = typed.trim().toLowerCase() === fullName.toLowerCase()

  if (!open) {
    return (
      <Button variant="ghost" icon="delete" aria-label={`Remove ${fullName}`} onClick={() => setOpen(true)} className="relative">
        Remove
      </Button>
    )
  }
  return (
    <div role="alertdialog" aria-labelledby={titleId} className="relative mt-2 w-full space-y-2 rounded-lg border border-line bg-canvas p-3 text-body-md">
      <p id={titleId} className="font-semibold">Remove {fullName}?</p>
      <p className="text-fg-2">
        This erases everything this platform stored for it: snapshots, analysis results, the search index, AI insights and answers,
        conversations and investigations. Nothing on GitHub is touched. This cannot be undone.
      </p>
      <Input
        aria-label={`Type ${fullName} to confirm`}
        placeholder={fullName}
        value={typed}
        onChange={(event) => setTyped(event.target.value)}
        autoComplete="off"
      />
      {remove.error && <p role="alert" className="text-[color:var(--t-failed-fg)]">{remove.error.message}</p>}
      <div className="flex flex-wrap gap-2">
        <Button
          variant="danger"
          busy={remove.isPending}
          disabled={!confirmed}
          onClick={() => remove.mutate(repositoryId)}
        >
          Remove permanently
        </Button>
        <Button
          variant="secondary"
          onClick={() => {
            setOpen(false)
            setTyped('')
            remove.reset()
          }}
        >
          Cancel
        </Button>
      </div>
    </div>
  )
}
