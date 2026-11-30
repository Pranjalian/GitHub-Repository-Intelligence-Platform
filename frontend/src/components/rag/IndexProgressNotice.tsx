import { useEffect, useRef, useState } from 'react'
import { isIndexInFlight, isIndexSearchable, type IndexState, type IndexStatus } from '../../types/api'
import { Notice } from '../ui/Layout'

/** True for a few seconds after an index job that was running has finished, so the page can say it is ready now. */
export function useIndexReady(status: IndexState | undefined): boolean {
  const previous = useRef<IndexState | undefined>(undefined)
  const [ready, setReady] = useState(false)
  useEffect(() => {
    const finished = previous.current !== undefined && isIndexInFlight(previous.current) && isIndexSearchable(status)
    previous.current = status
    if (!finished) return
    setReady(true)
    const timer = setTimeout(() => setReady(false), 10_000)
    return () => clearTimeout(timer)
  }, [status])
  return ready
}

/** "Expect less than a minute." / "Expect up to about 3 min more.": rounded up and deliberately rough, because it is an upper bound. */
function expectText(seconds: number, more: boolean): string {
  const tail = more ? ' more' : ''
  return seconds < 60 ? `Expect less than a minute${tail}.` : `Expect up to about ${Math.ceil(seconds / 60)} min${tail}.`
}

/**
 * How long to wait, from the backend's upper bound for the embedding phase and the time since the job started.
 * Null when there is no estimate (no pause configured, or embeddings are not made).
 */
export function waitText(status: IndexStatus, now: number = Date.now()): string | null {
  const total = status.embeddingEstimateSeconds
  if (total == null) return null
  // every embedding is already stored (a re-index of unchanged code): only the chunks are rebuilt
  if (total === 0) return 'The embeddings are already stored, so this only needs a moment.'
  if (status.status !== 'INDEXING' || !status.startedAt) return expectText(total, false)
  const elapsed = Math.max(0, (now - Date.parse(status.startedAt)) / 1000)
  const left = total - elapsed
  return left > 15 ? expectText(left, true) : 'This is taking a little longer than estimated, which is normal when the provider slows requests down.'
}

/**
 * What is blocked and what already works. Text search only needs the stored chunks, so it opens once the job has
 * stored them (`keywordSearchReady`) while the embeddings, which only Ask uses, are still being made. Symbol search
 * covers Java and Spring code only, so it is not offered as a general alternative.
 */
function whatOpens(context: 'ask' | 'search', textReady: boolean): string {
  if (context === 'ask') {
    return textReady ? 'Questions open when it finishes. Text search in Code Search already works.' : 'Questions open when it finishes.'
  }
  return textReady
    ? 'Text and Symbol search work now. Ask opens when the embeddings are finished.'
    : 'Text search opens as soon as the files are split into chunks (usually within a minute). Symbol search (Java and Spring code only) works now.'
}

const WHAT_IS_READY = {
  ask: 'Index ready. You can ask questions now.',
  search: 'Index ready. Text search and Ask are available now.',
} as const

/**
 * One notice for Ask and Code Search while an index job runs (what is happening, what is blocked, how long it
 * should take) and, briefly, once it has finished. Nothing is shown otherwise.
 */
export default function IndexProgressNotice({ status, context }: { status: IndexStatus | undefined; context: 'ask' | 'search' }) {
  const ready = useIndexReady(status?.status)
  if (status && isIndexInFlight(status.status)) {
    const wait = waitText(status)
    return (
      <Notice>
        <div role="status" className="space-y-0.5">
          <p className="font-medium">{status.status === 'QUEUED' ? 'Indexing is queued.' : 'Indexing is in progress.'} {whatOpens(context, status.keywordSearchReady)}</p>
          <p className="text-body-sm text-fg-2">
            {wait ? `${wait} ` : ''}You can leave this page; the index keeps building and this page opens up when it is done.
          </p>
        </div>
      </Notice>
    )
  }
  if (ready) {
    return (
      <Notice>
        <span role="status">{WHAT_IS_READY[context]}</span>
      </Notice>
    )
  }
  return null
}
