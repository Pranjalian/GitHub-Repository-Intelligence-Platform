import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import { analyzeRepository } from '../api/repositories'

/**
 * After a run was submitted: forget what the page knows about the repository's latest run and report, and fetch the
 * snapshot list again, so the page sees the NEW run (queued or running) and shows its progress and log instead of
 * the previous run's finished report. Await it before navigating.
 */
export function useRefreshAfterSubmit() {
  const queryClient = useQueryClient()
  return async () => {
    await Promise.all(
      ['snapshots', 'repository', 'repositories', 'report', 'repository-stats'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })),
    )
  }
}

/** Submits a URL; on 202 (new run) or 200 (reused run) goes to the repository page carrying the run id. */
export function useAnalyzeRepository() {
  const navigate = useNavigate()
  const refresh = useRefreshAfterSubmit()
  return useMutation({
    mutationFn: ({ url, forceRescan }: { url: string; forceRescan: boolean }) => analyzeRepository(url, forceRescan),
    onSuccess: async (response) => {
      await refresh()
      navigate(
        `/repositories/${response.repositoryId}?snapshot=${response.snapshotId}&run=${response.analysisRunId}`,
      )
    },
  })
}
