import { addMonths, differenceInCalendarMonths, parseISO } from 'date-fns'
import { create as createStore } from 'zustand'
import { currentMonth } from '@/components/month-nav'
import { isoDate, monthName } from '@/lib/format'
import { go } from '@/lib/place'
import { t } from '@/strings'

export type Tab = keyof typeof t.analysis.tabs
/** What a period is compared with: one told by how far back it is, a month or a year named by itself, or nothing. */
export type Compare = 'average' | 'previous' | 'second' | 'lastYear' | 'nothing' | (string & {})
export type Look = { tab: Tab; yearly: boolean; month: string; year: string; monthCompare: Compare; yearCompare: Compare; accountId: string | null; /** The row told in full in Categories; the biggest while there is none. */ picked: string | null }

/** How the page was left, for as long as the app is open. */
export const useLook = createStore<Look>()(() => ({ tab: 'summary', yearly: false, month: currentMonth(), year: currentMonth().slice(0, 4), monthCompare: 'previous', yearCompare: 'previous', accountId: null, picked: null }))

/** Opens the page at one category in a month. */
export const openInAnalysis = (categoryId: string | null, month: string) => {
  useLook.setState({ tab: 'categories', yearly: false, month, accountId: null, picked: categoryId ? `category:${categoryId}` : 'none' })
  go('analysis')
}

export const monthsAway = (month: string, by: number) => isoDate(addMonths(parseISO(`${month}-01`), by)).slice(0, 7)
/** How many the average of the twelve months before one is of, when nothing is recorded before [first]. */
export const averagedMonths = (month: string, first: string) => Math.max(0, Math.min(12, differenceInCalendarMonths(parseISO(`${month}-01`), parseISO(`${first}-01`))))

export const periodOf = ({ yearly, month, year }: Look) => (yearly ? year : month)

/** The very period to compare with, as the service takes it; null for none, or for the period itself. */
export function comparedOf(look: Look): string | null {
  const { yearly, month, year, monthCompare, yearCompare } = look
  const choice = yearly ? yearCompare : monthCompare
  const back = yearly ? { previous: String(Number(year) - 1) } : { average: 'average', previous: monthsAway(month, -1), second: monthsAway(month, -2), lastYear: monthsAway(month, -12) }
  const compared = choice === 'nothing' ? null : (back as Record<string, string>)[choice] ?? choice
  return compared === periodOf(look) ? null : compared
}

export const nameOfPeriod = (period: string) => (period.length === 4 ? period : monthName(`${period}-01`))

/** What it is called over a chart, and how a sentence names it after «més que», and after «per sobre». */
export function namesOf(compared: string, months: number) {
  if (compared === 'average') return { name: t.analysis.averageOf(months), than: t.analysis.theAverage, of: t.analysis.ofAverage }
  const name = nameOfPeriod(compared)
  const { inYear, inMonth, ofYear, ofMonth } = t.analysis
  return compared.length === 4 ? { name, than: inYear(name), of: ofYear(name) } : { name, than: inMonth(name.toLowerCase()), of: ofMonth(name.toLowerCase()) }
}

/** The things that explain most of a difference, by name: those that went the same way as the whole. */
export const reasonsFor = (difference: number, rows: { name: string; difference: number }[]) =>
  rows.filter((row) => row.difference !== 0 && row.difference > 0 === difference > 0).toSorted((a, b) => Math.abs(b.difference) - Math.abs(a.difference)).slice(0, 2).map(({ name }) => name)
