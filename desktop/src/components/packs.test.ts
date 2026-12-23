import { expect, test } from 'vitest'
import { packed } from './packs'

test('tiles that would cover one another are told together, by the heaviest', () => {
  const spot = (of: string, x: number, y: number, weight: number) => ({ of, x, y, weight })
  const packs = packed([spot('gym', 100, 50, 40), spot('light', 110, 54, 60), spot('rent', 112, 120, 360), spot('phone', 160, 50, 10)], 26)
  expect(packs.map(({ of, all }) => [of, all])).toEqual([['rent', ['rent']], ['light', ['light', 'gym']], ['phone', ['phone']]])
})
