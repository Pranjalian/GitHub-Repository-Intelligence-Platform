import { useState } from 'react'
import LiveLog from './LiveLog'

/**
 * The log of a finished run, kept on the report so it can still be read after the progress panel is gone. It is
 * collapsed (no stream is opened) until asked for, and open from the start right after an analysis was submitted
 * (the address carries that run), so the person who just pressed Analyze sees what happened. The backend keeps a
 * run's log in memory, so after a restart it says that none was recorded.
 */
export default function RunLog({ runId, defaultOpen = false }: { runId: string; defaultOpen?: boolean }) {
  const [open, setOpen] = useState(defaultOpen)
  return (
    <details open={open} onToggle={(event) => setOpen(event.currentTarget.open)} className="rounded-lg border border-line bg-surface">
      <summary className="cursor-pointer px-3 py-2 text-body-md font-medium">Run log <span className="font-normal text-muted">(what this analysis did, step by step)</span></summary>
      {open && (
        <div className="p-3 pt-0">
          <LiveLog runId={runId} title="Run log" />
        </div>
      )}
    </details>
  )
}
