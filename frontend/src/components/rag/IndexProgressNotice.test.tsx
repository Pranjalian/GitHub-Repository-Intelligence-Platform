import { act, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { indexStatus } from '../../test/fixtures'
import IndexProgressNotice, { waitText } from './IndexProgressNotice'

describe('waitText', () => {
  const started = '2026-11-29T10:00:00Z'
  const at = (seconds: number) => Date.parse(started) + seconds * 1000

  it('has no estimate to show when the backend gave none', () => {
    expect(waitText(indexStatus('INDEXING', { startedAt: started }), at(0))).toBeNull()
  })

  it('says there is nothing to wait for when every embedding is already stored (a re-index of unchanged code)', () => {
    const status = indexStatus('INDEXING', { embeddingEstimateSeconds: 0, startedAt: started })
    expect(waitText(status, at(5))).toBe('The embeddings are already stored, so this only needs a moment.')
    // not a countdown and never "about 0 min"
    expect(waitText(status, at(5))).not.toMatch(/min/)
  })

  it('gives the whole estimate while queued or before a start time is known', () => {
    expect(waitText(indexStatus('QUEUED', { embeddingEstimateSeconds: 336 }), at(0))).toBe('Expect up to about 6 min.')
    expect(waitText(indexStatus('INDEXING', { embeddingEstimateSeconds: 336, startedAt: null }), at(0))).toBe('Expect up to about 6 min.')
  })

  it('counts down from the start of the job', () => {
    const status = indexStatus('INDEXING', { embeddingEstimateSeconds: 336, startedAt: started })
    expect(waitText(status, at(0))).toBe('Expect up to about 6 min more.')
    expect(waitText(status, at(200))).toBe('Expect up to about 3 min more.')
    expect(waitText(status, at(300))).toBe('Expect less than a minute more.')
  })

  it('says it is taking longer than estimated instead of showing zero or a negative time', () => {
    const status = indexStatus('INDEXING', { embeddingEstimateSeconds: 336, startedAt: started })
    expect(waitText(status, at(330))).toMatch(/taking a little longer than estimated/)
    expect(waitText(status, at(900))).toMatch(/taking a little longer than estimated/)
  })
})

describe('IndexProgressNotice', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('says what is blocked and what still works, per page', () => {
    const { rerender } = render(<IndexProgressNotice status={indexStatus('INDEXING')} context="ask" />)
    expect(screen.getByText(/Indexing is in progress\. Questions open when it finishes\./)).toBeInTheDocument()
    expect(screen.getByText(/You can leave this page/)).toBeInTheDocument()

    rerender(<IndexProgressNotice status={indexStatus('QUEUED')} context="search" />)
    expect(screen.getByText(/Indexing is queued\. Text search opens as soon as the files are split into chunks/)).toBeInTheDocument()
    expect(screen.getByText(/Symbol search \(Java and Spring code only\) works now\./)).toBeInTheDocument()
  })

  it('says Text search already works once the chunks are stored, on both pages, while Ask still waits', () => {
    const status = indexStatus('INDEXING', { keywordSearchReady: true })
    const { rerender } = render(<IndexProgressNotice status={status} context="search" />)
    expect(screen.getByText(/Text and Symbol search work now\. Ask opens when the embeddings are finished\./)).toBeInTheDocument()

    rerender(<IndexProgressNotice status={status} context="ask" />)
    expect(screen.getByText(/Questions open when it finishes\. Text search in Code Search already works\./)).toBeInTheDocument()
  })

  it('shows nothing when no job is running and none has just finished', () => {
    const { container } = render(<IndexProgressNotice status={indexStatus('COMPLETED')} context="ask" />)
    expect(container).toBeEmptyDOMElement()
    const none = render(<IndexProgressNotice status={undefined} context="ask" />)
    expect(none.container).toBeEmptyDOMElement()
  })

  it('says the index is ready when a running job finishes, then goes away', () => {
    const { rerender, container } = render(<IndexProgressNotice status={indexStatus('INDEXING')} context="ask" />)
    rerender(<IndexProgressNotice status={indexStatus('COMPLETED')} context="ask" />)
    expect(screen.getByText('Index ready. You can ask questions now.')).toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(10_001)
    })
    expect(container).toBeEmptyDOMElement()
  })

  it('does not say ready for an index that was already complete when the page opened', () => {
    const { rerender, container } = render(<IndexProgressNotice status={indexStatus('COMPLETED')} context="search" />)
    rerender(<IndexProgressNotice status={indexStatus('COMPLETED_WITH_WARNINGS')} context="search" />)
    expect(container).toBeEmptyDOMElement()
  })
})
