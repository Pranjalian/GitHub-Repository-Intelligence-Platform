/**
 * The "primary language" of a snapshot. The language detector measures bytes per file extension, so stylesheets,
 * markup and data files compete with source code (spring-petclinic: CSS 54.4%, Java 27.5%). Those are skipped here;
 * reported shares are not changed. If only such languages exist, the largest of them is used.
 *
 * Mirrors backend/src/main/java/com/repointelligence/repository/application/PrimaryLanguage.java (the dashboard
 * rows use the backend's choice, this report card uses this one). Keep the two lists in step.
 */
export const NOT_PROGRAMMING = new Set([
  'CSS',
  'SCSS',
  'Less',
  'HTML',
  'JSON',
  'YAML',
  'XML',
  'TOML',
  'Properties',
  'INI',
  'Markdown',
  'reStructuredText',
  'AsciiDoc',
])

interface LanguageLike {
  name: string
  sharePercent?: number | string | null
}

const shareOf = (t: LanguageLike) => Number(t.sharePercent ?? 0) || 0

/** Largest share first; on a tie the alphabetically first name, like the backend. */
function byShareThenName(a: LanguageLike, b: LanguageLike): number {
  return shareOf(b) - shareOf(a) || a.name.localeCompare(b.name)
}

export function primaryLanguage<T extends LanguageLike>(languages: T[]): T | undefined {
  const programming = languages.filter((t) => !NOT_PROGRAMMING.has(t.name)).sort(byShareThenName)
  return programming[0] ?? [...languages].sort(byShareThenName)[0]
}

/**
 * The chosen language's share among programming languages only (percent, one decimal), so a Java project with a
 * large stylesheet reads "Java 94%", not "Java 28%". Per-language shares elsewhere stay on the all-files basis.
 * Unchanged when the chosen language is not a programming language, has no share, or nothing measurable remains.
 */
export function programmingShare<T extends LanguageLike>(languages: T[], chosen: T): number | null {
  if (chosen.sharePercent == null) return null
  const own = shareOf(chosen)
  if (NOT_PROGRAMMING.has(chosen.name)) return own
  const total = languages.filter((t) => !NOT_PROGRAMMING.has(t.name)).reduce((sum, t) => sum + shareOf(t), 0)
  return total > 0 ? Math.round((own * 1000) / total) / 10 : own
}

/** Programming languages first, then styles, markup, data and prose, each group keeping the input order. */
export function splitLanguages<T extends LanguageLike>(languages: T[]): { programming: T[]; other: T[] } {
  return {
    programming: languages.filter((t) => !NOT_PROGRAMMING.has(t.name)),
    other: languages.filter((t) => NOT_PROGRAMMING.has(t.name)),
  }
}

/**
 * Each language's share within its own group (percent, one decimal, adds up to about 100), for languages that have a share. A group
 * whose shares sum to nothing returns no entries.
 */
export function sharesWithinGroup<T extends LanguageLike>(group: T[]): Map<string, number> {
  const measured = group.filter((t) => t.sharePercent != null)
  const total = measured.reduce((sum, t) => sum + shareOf(t), 0)
  return new Map(total > 0 ? measured.map((t) => [t.name, Math.round((shareOf(t) * 1000) / total) / 10] as [string, number]) : [])
}
