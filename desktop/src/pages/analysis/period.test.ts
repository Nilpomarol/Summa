import { expect, test } from 'vitest'
import { averagedMonths, comparedOf, namesOf, reasonsFor, type Look } from './period'

const look: Look = { tab: 'summary', yearly: false, month: '2026-01', year: '2026', monthCompare: 'average', yearCompare: 'previous', accountId: null, picked: null }

test('a comparison follows the period it is made from', () => {
  const of = (change: Partial<Look>) => comparedOf({ ...look, ...change })
  expect(of({})).toBe('average')
  expect(of({ monthCompare: 'previous' })).toBe('2025-12')
  expect(of({ monthCompare: 'second' })).toBe('2025-11')
  expect(of({ monthCompare: 'lastYear' })).toBe('2025-01')
  expect(of({ monthCompare: '2025-08' })).toBe('2025-08')
  expect(of({ monthCompare: '2026-01' })).toBeNull()
  expect(of({ monthCompare: 'nothing' })).toBeNull()
  expect(of({ yearly: true })).toBe('2025')
  expect(of({ yearly: true, yearCompare: '2023' })).toBe('2023')
})

test('the average is of the months there are, up to twelve', () => {
  expect([averagedMonths('2026-01', '2025-11'), averagedMonths('2026-12', '2024-01'), averagedMonths('2025-11', '2025-11')]).toEqual([2, 12, 0])
})

test('a month is named as it is said', () => {
  expect(namesOf('2025-10', 1).than).toBe('a l’octubre 2025')
  expect(namesOf('2025-09', 1).than).toBe('al setembre 2025')
  expect(namesOf('2025', 1).than).toBe('el 2025')
  expect([namesOf('2025-10', 1).of, namesOf('2025-09', 1).of]).toEqual(['de l’octubre 2025', 'del setembre 2025'])
})

test('what explains a difference went the same way as it did', () => {
  const rows = [{ name: 'a', difference: 50 }, { name: 'b', difference: -900 }, { name: 'c', difference: 200 }, { name: 'd', difference: 100 }]
  expect(reasonsFor(10, rows)).toEqual(['c', 'd'])
  expect(reasonsFor(-10, rows)).toEqual(['b'])
})
