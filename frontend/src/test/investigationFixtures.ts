import type { AuditPage, AuditStep, Investigation, InvestigationReport, InvestigationSummary, InvestigationType, PriorityItem } from '../types/api'

export const RUN = '99999999-9999-9999-9999-999999999999'
export const PLANTED_SECRET = 'AKIA4HVZ7QK2M9TXR3WB'
export const LEDGER = 'ab'.repeat(32)

export const types: InvestigationType[] = [
  {
    id: 'TOP_RISKS',
    title: 'Top Risks Investigation',
    tag: 'Triage',
    description: 'Ranks the most important risks of this commit.',
    recommended: true,
    specialists: [
      { id: 'ARCHITECTURE', number: 2, title: 'Architecture' },
      { id: 'SECURITY', number: 4, title: 'Security' },
    ],
    budget: { maxAiCalls: 6, maxTokens: 40000, maxToolInvocations: 40, maxDurationSeconds: 300 },
    scope: ['Architecture', 'Code Quality', 'Security', 'Impact Analysis'],
  },
  {
    id: 'FULL_REVIEW',
    title: 'Full Review Investigation',
    tag: 'Comprehensive',
    description: 'Runs all eight specialists.',
    recommended: false,
    specialists: [],
    budget: { maxAiCalls: 12, maxTokens: 90000, maxToolInvocations: 80, maxDurationSeconds: 600 },
    scope: ['All 8 specialists'],
  },
]

export function summary(extra: Partial<InvestigationSummary> = {}): InvestigationSummary {
  return {
    id: RUN,
    repositoryId: '11111111-1111-1111-1111-111111111111',
    snapshotId: '22222222-2222-2222-2222-222222222222',
    commitSha: 'a'.repeat(40),
    type: 'TOP_RISKS',
    status: 'COMPLETED',
    partial: false,
    budgetReason: null,
    failureReason: null,
    requestedAt: '2026-11-29T10:00:00Z',
    startedAt: '2026-11-29T10:00:01Z',
    completedAt: '2026-11-29T10:02:35Z',
    durationMs: 154000,
    specialistCount: 4,
    aiCalls: 5,
    maxAiCalls: 6,
    tokensUsed: 4800,
    tokensEstimated: false,
    maxTokens: 40000,
    estimatedCost: null,
    currency: null,
    ...extra,
  }
}

export function priority(rank: number, extra: Partial<PriorityItem> = {}): PriorityItem {
  return {
    rank,
    score: 80 - rank,
    maxScore: 100,
    severity: 'HIGH',
    area: 'Security',
    alsoFlaggedBy: [],
    title: `Risk number ${rank}`,
    description: 'A hard-coded credential.',
    evidence: {
      filePath: 'src/main/java/com/example/shop/Audit.java',
      line: 12,
      sourceUrl: 'https://github.com/octo/demo/blob/aaa/src/main/java/com/example/shop/Audit.java#L12',
      occurrences: 1,
      ruleId: 'aws-key',
      analyzers: ['secret-scan'],
      confidence: 'DETECTED',
      excerpt: 'key=[REDACTED]',
      fingerprint: 'fp',
    },
    remedy: 'Rotate the key and load it from the environment.',
    criteria: [
      { id: 'severity', label: 'Severity', value: 'HIGH', points: 34, maxPoints: 45, explanation: 'x' },
      { id: 'confidence', label: 'Confidence', value: 'DETECTED', points: 10, maxPoints: 10, explanation: 'x' },
    ],
    links: [{ kind: 'finding', label: 'Finding', findingId: 'f1', filePath: null, line: null, sourceUrl: null, query: null }],
    aiNote: null,
    ...extra,
  }
}

export function report(extra: Partial<InvestigationReport> = {}): InvestigationReport {
  return {
    type: 'TOP_RISKS',
    title: 'Investigation Report: Top Risks Investigation',
    status: 'FINAL',
    partialReason: null,
    executiveAbstract: {
      statements: [
        { text: 'Scope: octo/demo at commit aaaaaaa.', origin: 'DETERMINISTIC', evidence: ['scope.confirm'] },
        { text: 'Address the credential first.', origin: 'AI', evidence: [] },
      ],
      deterministicFacts: 1,
      aiStatements: 1,
    },
    kpis: {
      findingsByCategory: { SECURITY: { CRITICAL: 0, HIGH: 1, MEDIUM: 0, LOW: 0, INFO: 0 }, ARCHITECTURE: null },
      vulnerabilities: { status: 'NOT_CHECKED', vulnerable: null, total: 12, note: 'Known vulnerabilities were not checked.' },
      coverage: { status: 'UNAVAILABLE', linePercent: null, note: 'Coverage is unavailable: no report.' },
      testClasses: null,
    },
    priorityModel: {
      formula: 'score = severity + confidence (maximum 100)',
      maxScore: 100,
      factors: [{ id: 'severity', label: 'Severity', maxPoints: 45, description: 'As stored.' }],
    },
    priorities: [priority(1, { aiNote: 'Fix this first.' }), priority(2), priority(3), priority(4)],
    provenance: {
      deterministic: [{ excerpt: 'key=[REDACTED]', reference: 'Audit.java:12', sourceUrl: null }],
      aiReasoning: [{ role: 'Synthesis', text: 'The credential is the main concern.', provider: 'ollama', model: 'llama3.2', latencyMs: 1200, fromCache: false, stepOrdinal: 9 }],
    },
    specialists: [
      {
        role: 'SECURITY',
        number: 4,
        title: 'Security',
        status: 'ISSUES',
        issueCount: 1,
        summary: '1 security finding.',
        items: [{ title: 'AWS key', detail: null, severity: 'HIGH', confidence: 'DETECTED', filePath: 'Audit.java', line: 12, sourceUrl: null, ruleId: 'aws-key' }],
        tools: ['findings.list'],
        limitations: [],
        ai: null,
        additionalEvidence: [],
        stepOrdinals: [2],
      },
      {
        role: 'ARCHITECTURE',
        number: 2,
        title: 'Architecture',
        status: 'UNAVAILABLE',
        issueCount: 0,
        summary: 'Architecture was not analyzed.',
        items: [],
        tools: [],
        limitations: ['No architecture analyzer applies.'],
        ai: null,
        additionalEvidence: [],
        stepOrdinals: [],
      },
    ],
    uncertainties: ['Repository code is never executed.'],
    nextSteps: [{ title: 'Run the tests around Audit', command: "./mvnw -B test -Dtest='Audit*'", note: 'Shown, not executed.' }],
    ai: { status: 'OK', reason: null, provider: 'ollama', model: 'llama3.2', promptVersion: 'v1', calls: 5, tokens: 4800 },
    ...extra,
  }
}

export function investigation(extra: Partial<Investigation> = {}): Investigation {
  return {
    id: RUN,
    repositoryId: '11111111-1111-1111-1111-111111111111',
    snapshotId: '22222222-2222-2222-2222-222222222222',
    commitSha: 'a'.repeat(40),
    type: 'TOP_RISKS',
    typeTitle: 'Top Risks Investigation',
    status: 'COMPLETED',
    partial: false,
    budgetReason: null,
    failureReason: null,
    cancelRequested: false,
    requestedAt: '2026-11-29T10:00:00Z',
    startedAt: '2026-11-29T10:00:01Z',
    completedAt: '2026-11-29T10:02:35Z',
    durationMs: 154000,
    budgets: { maxAiCalls: 6, maxTokens: 40000, maxToolInvocations: 40, maxDurationMs: 300000 },
    usage: { aiCalls: 5, tokensUsed: 4800, tokensEstimated: false, toolInvocations: 9, steps: 14, estimatedCost: null, currency: null, writeInvocations: 0 },
    progress: [
      { role: 'ARCHITECTURE', number: 2, title: 'Architecture', status: 'COMPLETED', steps: 3, durationMs: 800, tools: ['architecture.report'], tokens: 900 },
      { role: 'SECURITY', number: 4, title: 'Security', status: 'RUNNING', steps: 1, durationMs: 100, tools: ['findings.list'], tokens: 0 },
      { role: 'IMPACT', number: 6, title: 'Impact Analysis', status: 'QUEUED', steps: 0, durationMs: 0, tools: [], tokens: 0 },
    ],
    report: report(),
    ledgerHash: LEDGER,
    chainVerified: true,
    provider: null,
    ...extra,
  }
}

export function step(ordinal: number, extra: Partial<AuditStep> = {}): AuditStep {
  return {
    id: `step-${ordinal}`,
    ordinal,
    role: 'SECURITY',
    roleTitle: 'Security',
    toolId: 'findings.list',
    engine: 'DETERMINISTIC',
    status: 'SUCCESS',
    writeAction: false,
    startedAt: '2026-11-29T10:00:02Z',
    offsetMs: ordinal * 100,
    durationMs: 40,
    inputs: { category: 'SECURITY' },
    output: { total: 1 },
    outputText: '1 of 1 SECURITY findings read.',
    evidence: [{ kind: 'FINDING', label: 'AWS key', filePath: 'src/Audit.java', startLine: 12, sourceUrl: 'https://github.com/octo/demo/blob/aaa/src/Audit.java#L12' }],
    warnings: [],
    ai: null,
    inputTokens: null,
    outputTokens: null,
    tokensEstimated: false,
    prevHash: '0'.repeat(64),
    recordHash: String(ordinal).repeat(64).slice(0, 64),
    ...extra,
  }
}

export function auditPage(items: AuditStep[], extra: Partial<AuditPage> = {}): AuditPage {
  return {
    items,
    page: 0,
    size: 10,
    totalElements: items.length,
    totalPages: 1,
    totalSteps: items.length,
    aiSteps: items.filter((s) => s.engine === 'AI').length,
    writeInvocations: 0,
    totalDurationMs: 400,
    tokens: 960,
    tokensEstimated: false,
    roleCounts: { SECURITY: items.length },
    ledgerHash: LEDGER,
    chainVerified: true,
    verifiedSteps: items.length,
    ...extra,
  }
}
