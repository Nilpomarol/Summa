import { expect, test } from 'vitest'
import { pack } from './pack'

const lanes = (days: number[]) => pack(days.map((day) => ({ day })), 5, 31).map(({ day, lane, left }) => [day, lane, left])

test('cards of near days go one over another, the earliest furthest from the line, and stay in the month', () => {
  expect(lanes([1, 3, 5, 12])).toEqual([[1, 2, 0.5], [3, 1, 2.5], [5, 0, 4.5], [12, 0, 11.5]])
  expect(lanes([20, 28, 31])).toEqual([[20, 0, 19.5], [28, 1, 26], [31, 0, 26]])
  expect(new Set(lanes([4, 4, 4]).map(([, lane]) => lane)).size).toBe(3)
})
