import type { FlowLink, FlowNode } from '@/components/charts'
import { NO_COLOR } from '@/components/cells'
import type { AnalysisView } from '@/data/api'
import { t } from '@/strings'
import { inkOf, KIND_ORDER, KINDS, nameOf } from './parts'

/** The most rows it ends in, and incomes it starts from; the smaller ones go together. */
const ENDS = 8
const STARTS = 5

/**
 * Where the money comes from, what kind of spending it goes to and on what. What came back of something, more than
 * was spent on it, is one more thing that comes in; and what does not match, what is [kept] or what there already was.
 */
export function flowOf({ flows, rows, income }: Pick<AnalysisView, 'flows' | 'rows' | 'income'>, kept: string): { nodes: FlowNode[]; links: FlowLink[] } {
  const sum = (all: { cents: number }[]) => all.reduce((total, { cents }) => total + cents, 0)
  if (![...flows, ...income].some(({ cents }) => cents !== 0)) return { nodes: [], links: [] }
  const spent = flows.filter(({ cents }) => cents > 0)
  const incomes = income.filter(({ cents }) => cents > 0)
  const mostly = incomes.length <= STARTS + 1 ? incomes : incomes.slice(0, STARTS)
  const back = -sum(flows.filter(({ cents }) => cents < 0))
  const left = sum(incomes) + back - sum(spent)
  const sources = [
    ...mostly.map((row) => ({ key: `income:${row.key}`, name: nameOf(row), color: 'var(--chart-3)', cents: row.cents, opens: true })),
    { key: 'income', name: t.analysis.flow.others, color: 'var(--chart-3)', cents: sum(incomes) - sum(mostly), opens: false },
    { key: 'back', name: t.analysis.flow.back, color: 'var(--chart-3)', cents: back, opens: false },
    { key: 'before', name: t.analysis.flow.before, color: NO_COLOR, cents: Math.max(0, -left), opens: false },
  ].filter(({ cents }) => cents > 0)

  // One alone is where it all starts.
  const [first, second] = sources
  const start = second ? { key: 'all', name: left < 0 ? t.analysis.spent : t.analysis.income, color: left < 0 ? 'var(--chart-4)' : 'var(--chart-3)' } : first

  const kinds = KIND_ORDER.filter((kind) => spent.some((flow) => flow.kind === kind))
  const ends = rows.map((row) => ({ row, cents: sum(spent.filter(({ key }) => key === row.key)) })).filter(({ cents }) => cents > 0).toSorted((a, b) => b.cents - a.cents)
  // With one left over there is room for it by itself.
  const top = ends.length <= ENDS + 1 ? ends : ends.slice(0, ENDS)
  const named = new Set(top.map(({ row }) => row.key))
  const endOf = (key: string) => (named.has(key) ? key : 'others')
  const among = (kind: (typeof kinds)[number], end: string) => sum(spent.filter((flow) => flow.kind === kind && endOf(flow.key) === end))
  // Beside the kind the most of it is of, so few of them cross.
  const place = (end: string) => kinds.indexOf(kinds.toSorted((a, b) => among(b, end) - among(a, end))[0])

  const nodes: FlowNode[] = [
    ...(second ? sources.map(({ key, name, color, opens }) => ({ key, name, color, side: 'start' as const, opens })) : []),
    { ...start, side: second ? 'middle' : 'start' },
    ...kinds.map((kind) => ({ key: kind, ...KINDS[kind], side: 'middle' as const })),
    ...top.toSorted((a, b) => place(a.row.key) - place(b.row.key)).map(({ row }) => ({ key: row.key, name: nameOf(row), color: inkOf(row), side: 'end' as const, opens: true })),
    ...(top.length < ends.length ? [{ key: 'others', name: t.analysis.others, color: NO_COLOR, side: 'end' as const }] : []),
    ...(left > 0 ? [{ key: 'kept', name: kept, color: 'var(--chart-3)', side: 'middle' as const }] : []),
  ]
  const links: FlowLink[] = [
    ...(second ? sources.map(({ key, cents }) => ({ from: key, to: 'all', cents })) : []),
    ...kinds.map((kind) => ({ from: start.key, to: kind, cents: sum(spent.filter((flow) => flow.kind === kind)) })),
    ...kinds.flatMap((kind) => [...named, 'others'].map((end) => ({ from: kind, to: end, cents: among(kind, end) }))),
    { from: start.key, to: 'kept', cents: Math.max(0, left) },
  ].filter(({ cents }) => cents > 0)
  return { nodes, links }
}
