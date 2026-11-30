import SnapshotPageFrame from '../components/rag/SnapshotPageFrame'
import InvestigationStart from '../components/investigations/InvestigationStart'

/** `/repositories/:repositoryId/investigations?snapshot=`: start an investigation and the history of this commit. */
export default function InvestigationsPage() {
  return (
    <SnapshotPageFrame title="Automated Code Investigations" subtitle="deterministic tools first, bounded AI synthesis">
      {({ repositoryId, snapshotId, commitSha }) => <InvestigationStart repositoryId={repositoryId} snapshotId={snapshotId} commitSha={commitSha} />}
    </SnapshotPageFrame>
  )
}
