import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  cancelInvestigation,
  getAuditPage,
  getInvestigation,
  getInvestigationTypes,
  listInvestigations,
  startInvestigation,
  type AuditFilters,
} from '../api/investigations'
import { isInvestigationActive, type InvestigationTypeId } from '../types/api'

export const useInvestigationTypes = () => useQuery({ queryKey: ['investigation-types'], queryFn: getInvestigationTypes, staleTime: 60_000 })

/** History of one commit; refreshes while any investigation of it is still running. */
export const useInvestigations = (repositoryId: string, snapshotId: string) =>
  useQuery({
    queryKey: ['investigations', repositoryId, snapshotId],
    queryFn: () => listInvestigations(repositoryId, snapshotId),
    refetchInterval: (query) => (query.state.data?.some((i) => isInvestigationActive(i.status)) ? 2000 : false),
  })

/** One investigation; polls every 1.5 s until it reaches a terminal state, then stops. */
export const useInvestigation = (id: string) =>
  useQuery({
    queryKey: ['investigation', id],
    queryFn: () => getInvestigation(id),
    refetchInterval: (query) => (!query.state.data || isInvestigationActive(query.state.data.status) ? 1500 : false),
  })

export function useStartInvestigation(repositoryId: string, snapshotId: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ type, provider }: { type: InvestigationTypeId; provider?: string | null }) =>
      startInvestigation(repositoryId, snapshotId, type, provider),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['investigations', repositoryId, snapshotId] }),
  })
}

export function useCancelInvestigation(id: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: () => cancelInvestigation(id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['investigation', id] }),
  })
}

export const useAuditPage = (id: string, filters: AuditFilters) =>
  useQuery({ queryKey: ['investigation-audit', id, filters], queryFn: () => getAuditPage(id, filters), placeholderData: keepPreviousData })
