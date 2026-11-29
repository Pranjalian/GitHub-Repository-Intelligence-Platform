import type { Technology, TechnologyKind } from '../../types/api'
import ConfidenceBadge from '../ui/ConfidenceBadge'
import { SegmentedBar, chartColor } from '../ui/Charts'
import { Accordion } from '../ui/Controls'
import { Card } from '../ui/Layout'
import { sharesWithinGroup, splitLanguages } from '../../lib/primaryLanguage'

const kindOrder: [TechnologyKind, string][] = [
  ['LANGUAGE', 'Languages'],
  ['FRAMEWORK', 'Frameworks'],
  ['BUILD_TOOL', 'Build tools'],
  ['PACKAGE_MANAGER', 'Package managers'],
  ['DATABASE', 'Databases & persistence'],
  ['TEST_FRAMEWORK', 'Test frameworks'],
  ['DEPLOYMENT', 'Deployment'],
]

/** "pom.xml:21 matched rule spring-boot-starter-parent": path and signal as plain text (they come from repository files). */
function EvidenceList({ technology }: { technology: Technology }) {
  const evidence = technology.evidence ?? []
  if (evidence.length === 0) return <p className="text-body-sm text-muted">No file evidence was recorded for this detection.</p>
  return (
    <ul className="space-y-1">
      {evidence.map((e, i) => (
        <li key={i} className="font-mono text-body-sm">
          <span className="text-fg">
            {e.path}
            {e.line != null ? `:${e.line}` : ''}
          </span>
          {e.signal && <span className="text-fg-2"> matched rule {e.signal}</span>}
        </li>
      ))}
    </ul>
  )
}

export default function TechStack({ technologies }: { technologies: Technology[] }) {
  const sections = buildSections(technologies)
  if (technologies.length === 0) {
    return (
      <Card icon="dependencies" title="Technology Stack & Evidence">
        <div role="region" aria-label="Technology stack">
          <p className="text-body-md text-fg-2">No technologies were detected in this repository.</p>
        </div>
      </Card>
    )
  }
  return (
    <Card icon="dependencies" title="Technology Stack & Evidence" meta="Grouped by kind · deterministic rule matches">
      <div role="region" aria-label="Technology stack" className="space-y-5">
        {sections.map((section) => {
          const shares = section.items.filter((t) => section.shares.has(t.name))
          const colorOf = (i: number) => (section.colors ? section.colors[i % section.colors.length] : chartColor(i))
          return (
            <div key={section.key} className="space-y-2">
              <h3 className="font-mono text-label-sm uppercase tracking-wider text-muted">{section.title}</h3>
              {shares.length > 0 && (
                <div className="space-y-1">
                  <SegmentedBar label={section.barLabel} segments={shares.map((t, i) => ({ label: t.name, value: section.shares.get(t.name) ?? 0, color: colorOf(i) }))} />
                  <p className="flex flex-wrap gap-x-3 text-body-sm text-fg-2">
                    {shares.map((t, i) => (
                      <span key={t.name} className="inline-flex items-center gap-1">
                        <span aria-hidden="true" className="size-2 rounded-sm" style={{ background: colorOf(i) }} />
                        {t.name} {(section.shares.get(t.name) ?? 0).toFixed(1)}%
                      </span>
                    ))}
                  </p>
                  {section.basis && <p className="text-body-sm text-muted">{section.basis}</p>}
                </div>
              )}
              <ul className="space-y-1.5">
                {section.items.map((technology) => (
                  <li key={`${technology.kind}-${technology.name}`}>
                    <Accordion
                      title={
                        <span className="flex items-baseline gap-2">
                          <span className="font-semibold">{technology.name}</span>
                          {technology.version && <span className="text-fg-2">{technology.version}</span>}
                          {section.shares.has(technology.name) && <span className="font-mono text-body-sm text-fg-2">{(section.shares.get(technology.name) ?? 0).toFixed(1)}%</span>}
                        </span>
                      }
                      right={<ConfidenceBadge confidence={technology.confidence} />}
                    >
                      <EvidenceList technology={technology} />
                    </Accordion>
                  </li>
                ))}
              </ul>
            </div>
          )
        })}
      </div>
    </Card>
  )
}

interface Section {
  key: string
  title: string
  items: Technology[]
  /** Share of each item within this section only (percent, adds up to 100). Empty for kinds without a share. */
  shares: Map<string, number>
  barLabel: string
  basis?: string
  /** Segment colours for this section's bar; the shared chart palette when absent. */
  colors?: string[]
}

/**
 * Styles, markup and data get their own colours, in an order where neighbouring segments contrast (amber, purple,
 * green, orange, sky, slate, indigo). Using the shared palette from its start made this bar look like one indigo
 * block, because the first language is usually most of it, and repeated the colours of the bar above.
 */
const SIDE_GROUP_COLORS = ['#fbbf24', '#a855f7', '#10b981', '#f97316', '#38bdf8', '#94a3b8', '#6366f1']

/**
 * Sections to show. Languages are split in two so that the shares mean one thing each: programming languages
 * among themselves, and styles, markup and data among themselves (the detector counts bytes of all of them
 * together, which made a large stylesheet look like the main language).
 */
function buildSections(technologies: Technology[]): Section[] {
  return kindOrder.flatMap(([kind, title]): Section[] => {
    const items = technologies.filter((technology) => technology.kind === kind)
    if (items.length === 0) return []
    if (kind !== 'LANGUAGE') return [{ key: kind, title, items, shares: new Map(), barLabel: '' }]
    const { programming, other } = splitLanguages(items)
    const sections: Section[] = []
    if (programming.length > 0) {
      sections.push({
        key: 'LANGUAGE-programming',
        title: 'Programming languages',
        items: programming,
        shares: sharesWithinGroup(programming),
        barLabel: 'Programming language share',
        basis: 'Share among programming languages only.',
      })
    }
    if (other.length > 0) {
      sections.push({
        key: 'LANGUAGE-other',
        title: 'Styles, markup and data',
        items: other,
        shares: sharesWithinGroup(other),
        barLabel: 'Styles, markup and data share',
        basis: 'Share among these file types only, not of the whole repository.',
        colors: SIDE_GROUP_COLORS,
      })
    }
    return sections
  })
}
