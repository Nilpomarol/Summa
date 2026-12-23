import { CalendarDays, type LucideIcon } from 'lucide-react'
import { create as createStore } from 'zustand'
import { persist } from 'zustand/middleware'
import { IconTile, NO_COLOR } from '@/components/cells'
import type { Part } from '@/components/charts'
import type { TripPart, TripRow, TripType } from '@/data/api'
import { dayMonth, shortDate, todayDate } from '@/lib/format'
import { categoryIcons, iconOf } from '@/lib/icons'
import { NONE } from '@/pages/movements/finding'
import { t } from '@/strings'

/** Its own, or what stands for its type while it has none. */
const typeIcons: Record<TripType, LucideIcon> = { TRIP: categoryIcons.flight, CELEBRATION: categoryIcons.celebration, OTHER: CalendarDays }
export const tripIconOf = (icon: string | null, type: TripType) => (icon ? iconOf(icon) : typeIcons[type])
export const TripTile = ({ trip: { icon, color, type }, medium, large }: { trip: Pick<TripRow, 'icon' | 'color' | 'type'>; medium?: boolean; large?: boolean }) => <IconTile medium={medium} large={large} icon={tripIconOf(icon, type)} color={color ?? NO_COLOR} />

export const tintOf = ({ color }: TripRow) => `color-mix(in oklab, ${color ?? NO_COLOR} 16%, var(--card))`

/** How long until it starts or which of its days today is, that it is past its end though nobody has said so, or else its state. */
export const whenOf = ({ startsIn, day, days, status, endDate }: TripRow) =>
  startsIn === 1 ? t.trip.tomorrow : startsIn !== null ? t.trip.startsIn(startsIn) : day !== null ? (days === null ? t.trip.day(day) : t.trip.dayOf(day, days))
    : status !== 'FINISHED' && endDate && endDate < todayDate() ? t.trip.ended(dayMonth(endDate)) : t.trip.status[status]

export const datesOf = ({ startDate, endDate, days }: TripRow) => {
  const dates = startDate && endDate ? (startDate === endDate ? shortDate(startDate) : t.trip.range(shortDate(startDate), shortDate(endDate))) : startDate ? t.trip.since(shortDate(startDate)) : endDate && shortDate(endDate)
  return [dates, days !== null && days > 1 && t.trip.daysOf(days)].filter(Boolean).join(' · ')
}

export type By = 'tags' | 'categories'
export const ways = [{ value: 'tags', label: t.trip.tags }, { value: 'categories', label: t.trip.categories }] as const
export type Measure = 'whole' | 'day'
type Look = { by: By; look: 'days' | 'table'; type: TripType | null; measure: Measure }
/** How the trips and each of them were left: what they are parted by, and the movements of one day by day or in a table; and of all of them, which type and what is told. */
export const useTripLook = createStore<Look>()(persist((): Look => ({ by: 'tags', look: 'days', type: null, measure: 'whole' }), { name: 'summa-trips' }))

/** What a trip is made of, as its bars tell it. */
export const partsOf = (parts: TripPart[], by: By): (Part & { slotCents: number[]; perDayCents: number })[] => parts.map(({ id, name, icon, color, cents, slotCents, perDayCents }) => ({
  key: id ?? NONE, name: name ?? (by === 'tags' ? t.noTag : t.noCategory), icon: id === null ? undefined : iconOf(icon), color: color ?? NO_COLOR, cents, slotCents, perDayCents,
}))
