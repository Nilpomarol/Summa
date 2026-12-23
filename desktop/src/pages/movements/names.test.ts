import { expect, test } from 'vitest'
import { usedNames } from './names'

const of = (name: string, date: string, categoryId: string | null = null, type: 'expense' | 'income' = 'expense') => ({ name, date, categoryId, type })

test('a name is offered once, as it is written most, with its last category', () => {
  const movements = [of('Cafè', '2026-03-01', 'bars'), of('Cafè', '2026-01-01', 'food'), of('cafe', '2026-04-01'), of('Bar cafeteria', '2026-02-01'), of('Cafetera', '2026-02-01', null, 'income')]
  expect(usedNames(movements, 'expense', 'CAF')).toEqual([{ name: 'Cafè', categoryId: 'bars' }, { name: 'Bar cafeteria', categoryId: null }])
  expect(usedNames(movements, 'expense', 'cafe').map(({ name }) => name)).toEqual(['Cafè', 'Bar cafeteria'])
  expect(usedNames(movements, 'expense', 'Cafè').map(({ name }) => name)).toEqual(['Bar cafeteria'])
  expect(usedNames(movements, 'expense', ' ')).toEqual([])
})
