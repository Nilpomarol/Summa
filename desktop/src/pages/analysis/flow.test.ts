import { expect, test } from 'vitest'
import type { AnalysisRow, AnalysisView } from '@/data/api'
import { flowOf } from './flow'

const row = (key: string, cents: number) => ({ key, name: key, color: '#336699', cents }) as AnalysisRow
const through = (view: Pick<AnalysisView, 'flows' | 'rows' | 'income'>) => {
  const { nodes, links } = flowOf(view, 'kept')
  const sum = (all: typeof links) => all.reduce((total, { cents }) => total + cents, 0)
  // Every link has both its ends, and what goes into something in the middle comes out of it.
  expect(links.every(({ from, to }) => [from, to].every((key) => nodes.some((node) => node.key === key)))).toBe(true)
  nodes.filter(({ key, side }) => side === 'middle' && key !== 'kept').forEach(({ key }) => expect(sum(links.filter(({ from }) => from === key))).toBe(sum(links.filter(({ to }) => to === key))))
  return (key: string) => sum(links.filter(({ from, to }) => from === key || to === key))
}

test('what is not spent of what comes in is kept', () => {
  const at = through({ income: [row('pay', 1000)], rows: [row('home', 300), row('food', 100)], flows: [{ kind: 'RECURRING', key: 'home', cents: 300 }, { kind: 'VARIABLE', key: 'food', cents: 100 }] })
  expect([at('kept'), at('home'), at('before'), at('all')]).toEqual([600, 300, 0, 0])
})

test('what is spent past what comes in is from before, and what came back comes in', () => {
  const at = through({ income: [], rows: [row('home', -50), row('food', 100)], flows: [{ kind: 'RECURRING', key: 'home', cents: -50 }, { kind: 'VARIABLE', key: 'food', cents: 100 }] })
  expect([at('before'), at('back'), at('kept'), at('home')]).toEqual([50, 50, 0, 0])
})

test('without anything there is nothing to draw', () => {
  expect(flowOf({ income: [], rows: [], flows: [] }, 'kept').links).toEqual([])
})

test('the small ones go together', () => {
  const rows = Array.from({ length: 12 }, (_, at) => row(`c${at}`, 100 - at))
  const at = through({ income: [], rows, flows: rows.map(({ key, cents }) => ({ kind: 'VARIABLE', key, cents })) })
  expect(at('others')).toBe(92 + 91 + 90 + 89)
})
