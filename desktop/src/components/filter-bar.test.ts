import { expect, test } from 'vitest'
import { groupedAmount, inputCents, parseCents, typedAmount } from '@/lib/format'
import { applyFilters, putAway, type FilterField } from './filter-bar'

test('typed euros become whole cents, or nothing', () => {
  expect(['12', '12,5', '12.50', '1.234,56', '1,234.56', ' 90,50 € '].map(parseCents)).toEqual([1200, 1250, 1250, 123456, 123456, 9050])
  expect(['', 'abc', '-3', '1,234'].map(parseCents)).toEqual([null, null, null, null])
  expect(parseCents(inputCents(1999))).toBe(1999)
})

test('an amount is grouped as it is typed, and what cannot be one is refused', () => {
  expect(['', '123', '1234', '1.2345', '1234567,8', '0,05'].map(groupedAmount)).toEqual(['', '123', '1.234', '12.345', '1.234.567,8', '0,05'])
  expect(['1.2345', ',5', '1,', '1,234', '1,2,3', '12a'].map(typedAmount)).toEqual(['12345', ',5', '1,', null, null, null])
})

test('filters add up, and the values of one are alternatives', () => {
  type Row = { id: string; tags: string[]; date: string; cents: number }
  const rows: Row[] = [
    { id: 'a', tags: ['x'], date: '2026-01-31', cents: 100 },
    { id: 'b', tags: ['x', 'y'], date: '2026-02-01', cents: 200 },
    { id: 'c', tags: [], date: '2026-02-28', cents: 300 },
  ]
  const fields = [
    { id: 'tags', kind: 'options', options: [], of: (row: Row) => row.tags },
    { id: 'date', kind: 'dates', of: (row: Row) => row.date },
    { id: 'cents', kind: 'amounts', of: (row: Row) => row.cents },
  ].map((field) => ({ label: '', icon: null, ...field })) as unknown as FilterField<Row>[]
  const ids = (filters: Parameters<typeof applyFilters<Row>>[2]) => applyFilters(rows, fields, filters).map(({ id }) => id).join('')
  expect(ids({})).toBe('abc')
  expect(ids({ tags: { values: ['y', 'x'] } })).toBe('ab')
  expect(ids({ date: { from: '2026-02-01', to: '2026-02-28' } })).toBe('bc')
  expect(ids({ date: { from: '2026-02-01' }, cents: { max: 200 } })).toBe('b')
  expect(ids({ cents: { min: 100, max: 100 } })).toBe('a')
})

test('filters that do not fit are put away from the last, never one in use', () => {
  const away = (room: number, ...used: number[]) => [...putAway([100, 100, 100, 100], [0, 1, 2, 3].map((index) => used.includes(index)), room, 50)]
  expect(away(400)).toEqual([])
  expect(away(399)).toEqual([3])
  expect(away(250, 3)).toEqual([2, 1])
  expect(away(0, 0, 3)).toEqual([2, 1])
})
