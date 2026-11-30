import { useQuery } from '@tanstack/react-query'
import { useMatch, useSearchParams } from 'react-router'
import { getInvestigation } from '../api/investigations'
import { chooseSnapshot } from '../lib/snapshots'
import { isCompleted } from '../types/api'
import { useCoverage, useReport, useRepository, useSnapshots } from './queries'

/**
 * The repository (and commit) the current URL belongs to, for the shell: sidebar context card, nav
 * badges and the header breadcrumb. Reads the same cached queries the pages use, so it adds no requests.
 * `repositoryId` is undefined on global pages.
 *
 * An investigation's report and audit trail live at `/investigations/:id`, which has no repository in the URL.
 * There the repository and commit come from the investigation itself (same cache entry as the page, so no
 * extra request), so the sidebar and header keep showing the repository the run belongs to.
 */
export function useRepoContext() {
  const match = useMatch({ path: '/repositories/:repositoryId', end: false })
  const investigationMatch = useMatch({ path: '/investigations/:investigationId', end: false })
  const investigationId = investigationMatch?.params.investigationId
  const investigation = useQuery({
    queryKey: ['investigation', investigationId ?? ''],
    queryFn: () => getInvestigation(investigationId ?? ''),
    enabled: !!investigationId,
  })
  const raw = match?.params.repositoryId
  const repositoryId = raw && raw !== 'new' ? raw : investigationId ? investigation.data?.repositoryId : undefined
  const [searchParams] = useSearchParams()
  const repository = useRepository(repositoryId ?? '')
  const snapshots = useSnapshots(repositoryId ?? '')
  // enabled flags below keep these inert on global pages
  const requestedSnapshot = raw ? searchParams.get('snapshot') : (investigation.data?.snapshotId ?? null)
  const selected = snapshots.data ? chooseSnapshot(snapshots.data.items, requestedSnapshot) : undefined
  const completed = isCompleted(selected?.latestRun?.status)
  const report = useReport(repositoryId ?? '', selected?.id, !!repositoryId && completed)
  const coverage = useCoverage(repositoryId ?? '', selected?.id ?? '')
  return {
    repositoryId,
    repository: repositoryId ? repository.data : undefined,
    snapshots: repositoryId ? snapshots.data?.items : undefined,
    selected: repositoryId ? selected : undefined,
    completed,
    report: repositoryId ? report.data : undefined,
    coverage: repositoryId && completed && report.data ? coverage.data : undefined,
  }
}
