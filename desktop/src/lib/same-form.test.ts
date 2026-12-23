import { expect, test } from 'vitest'
import { sameForm } from './same-form'

const opened = { name: 'Cafè', amount: '1,20', members: [{ id: 'a', on: true }], showOptional: false }

test('a form put back as it was has nothing to lose', () => {
  expect(sameForm(opened, { ...opened })).toBe(true)
  // The service answers with the same fields, in its own order.
  expect(sameForm(opened, { showOptional: false, members: [{ on: true, id: 'a' }], amount: '1,20', name: 'Cafè' })).toBe(true)
  expect(sameForm(opened, { ...opened, showOptional: true })).toBe(true)
})

test('a change in any field counts, also inside a list', () => {
  expect(sameForm(opened, { ...opened, amount: '1,2' })).toBe(false)
  expect(sameForm(opened, { ...opened, members: [{ id: 'a', on: false }] })).toBe(false)
})
