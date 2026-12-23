import { format, isSameYear, parseISO } from 'date-fns'
import { ca } from 'date-fns/locale'

const euros = new Intl.NumberFormat('ca-ES', { style: 'currency', currency: 'EUR', useGrouping: 'always' })

/** Money is integer cents everywhere; this is the one place it becomes euros. */
export const money = (cents: number, signed = false) => `${signed && cents > 0 ? '+' : ''}${euros.format(cents / 100).replace('-', '−')}`

/** What was typed as euros, with a comma or a point, in cents; null when it is not an amount. */
export function parseCents(text: string): number | null {
  const clean = text.trim().replace(/[\s€]/g, '')
  // With both, the last one parts the cents and the other groups thousands.
  const decimal = clean.lastIndexOf(',') > clean.lastIndexOf('.') ? ',' : '.'
  const plain = clean.split(decimal === ',' ? '.' : ',').join('').replace(decimal, '.')
  return /^\d+(\.\d{1,2})?$/.test(plain) ? Math.round(Number(plain) * 100) : null
}

export const inputCents = (cents: number) => (cents / 100).toFixed(2).replace('.', ',')

/** What can stay in an amount field, less the dots that only group: digits and up to two decimals after a comma. Null when it cannot be an amount. */
export const typedAmount = (text: string) => { const plain = text.replace(/[.\s€]/g, ''); return /^\d*(,\d{0,2})?$/.test(plain) ? plain : null }

/** An amount as it is typed, with its thousands parted: `1234,5` reads `1.234,5`. */
export const groupedAmount = (text: string) => { const [whole, ...cents] = text.replaceAll('.', '').split(','); return [whole.replace(/\B(?=(\d{3})+$)/g, '.'), ...cents].join(',') }

const percents = new Intl.NumberFormat('ca-ES', { maximumFractionDigits: 2 })
/** Shares come in basis points: 5000 is 50 %. */
export const percent = (basisPoints: number) => `${percents.format(basisPoints / 100)} %`

export const capitalized = (text: string) => text.charAt(0).toUpperCase() + text.slice(1)

export const shortDate = (iso: string) => format(parseISO(iso), isSameYear(parseISO(iso), new Date()) ? 'd MMM' : 'd MMM yy', { locale: ca })
/** Without its year, where that is told beside it. */
export const dayMonth = (iso: string) => format(parseISO(iso), 'd MMM', { locale: ca })
export const monthName = (iso: string) => capitalized(format(parseISO(iso), 'LLLL yyyy', { locale: ca }))
export const dayName = (iso: string) => capitalized(format(parseISO(iso), isSameYear(parseISO(iso), new Date()) ? 'EEEE d MMM' : 'EEEE d MMM yy', { locale: ca }))
const longDates = new Intl.DateTimeFormat('ca-ES', { weekday: 'long', day: 'numeric', month: 'long' })
/** `Dimecres, 14 d’octubre` */
export const longDate = (iso: string) => capitalized(longDates.format(parseISO(iso)))
export const weekDay = (iso: string) => ['dg.', 'dl.', 'dt.', 'dc.', 'dj.', 'dv.', 'ds.'][parseISO(iso).getDay()]
export const longWeekDay = (iso: string) => format(parseISO(iso), 'EEEE', { locale: ca })
export const shortMonth = (iso: string) => format(parseISO(iso), 'LLL', { locale: ca })
/** A month in a narrow place: `ag. 26`. */
export const monthYear = (iso: string) => format(parseISO(iso), 'LLL yy', { locale: ca })
/** An instant, in this computer's own time. */
export const dateTime = (instant: string) => format(parseISO(instant), 'd MMM yyyy, H:mm', { locale: ca })
export const isoDate = (date: Date) => format(date, 'yyyy-MM-dd')

/** This day, as movements are dated. */
export const todayDate = () => isoDate(new Date())

/** Text as it is searched: no accents, no capitals. */
export const plainText = (text: string) => text.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()

/** Whether a text has every word of [query], in any order. */
export const sought = (query: string) => {
  const words = plainText(query).split(/\s+/).filter(Boolean)
  return (text: string) => { const plain = plainText(text); return words.every((word) => plain.includes(word)) }
}
