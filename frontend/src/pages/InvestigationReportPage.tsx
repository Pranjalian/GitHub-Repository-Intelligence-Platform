import { useParams } from 'react-router'
import AuditTrailView from '../components/investigations/AuditTrailView'
import InvestigationProgress from '../components/investigations/InvestigationProgress'
import InvestigationReportView from '../components/investigations/InvestigationReportView'
import { ErrorState, UnavailableState } from '../components/ui'
import { SkeletonRows } from '../components/ui/Layout'
import { useInvestigation } from '../hooks/investigations'
import { isInvestigationActive } from '../types/api'

/** `/investigations/:investigationId`: progress while the run is active, then the report. `/audit` shows the trail. */
export function InvestigationReportPage({ audit = false }: { audit?: boolean }) {
  const { investigationId = '' } = useParams()
  const investigation = useInvestigation(investigationId)

  if (investigation.isPending) return <SkeletonRows rows={4} label="Loading the investigation" />
  if (investigation.error) return <ErrorState title="Could not load the investigation" message={investigation.error.message} />
  const data = investigation.data
  if (audit) return <AuditTrailView investigation={data} />
  if (isInvestigationActive(data.status)) return <InvestigationProgress investigation={data} />
  if (!data.report) {
    return (
      <UnavailableState
        icon="investigation"
        title={data.status === 'FAILED' ? 'The investigation failed' : 'There is no report for this investigation'}
        reason={data.failureReason ?? 'The run ended before it produced a report. The audit trail shows what was recorded.'}
      />
    )
  }
  return <InvestigationReportView investigation={data} />
}

export default function InvestigationReportRoute() {
  return <InvestigationReportPage />
}
