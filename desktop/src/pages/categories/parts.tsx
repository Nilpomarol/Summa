import { IconTile, NO_COLOR } from '@/components/cells'
import type { CategoryFigures, CategoryRow, CategorySection } from '@/data/api'
import { iconOf } from '@/lib/icons'
import { t } from '@/strings'

/** What was spent in them, or what came in through them. */
export type Side = 'expense' | 'income'

export const nameOf = ({ name }: Pick<CategoryRow, 'name'>) => name ?? t.noCategory
export const CategoryTile = ({ row: { icon, color }, ...size }: { row: Pick<CategoryRow, 'icon' | 'color'>; medium?: boolean; large?: boolean }) => <IconTile icon={iconOf(icon)} color={color ?? NO_COLOR} {...size} />

/** The categories inside one. */
export const insideOf = ({ rows }: CategorySection, { id }: CategoryRow) => (id === null ? [] : rows.filter(({ parentId }) => parentId === id))

/** What a category is made of: each one [inside] it, the biggest first, and what goes in it directly. */
export function partsOf<Of>(row: CategoryRow, inside: CategoryRow[], of: (figures: CategoryFigures) => Of, less: (whole: Of, part: Of) => Of) {
  const parts = inside.toSorted((a, b) => b.figures.yearCents - a.figures.yearCents).map((one) => ({ key: one.id!, name: nameOf(one), color: one.color ?? NO_COLOR, cents: of(one.figures) }))
  return [...parts, { key: 'own', name: parts.length > 0 ? t.category.own : nameOf(row), color: row.color ?? NO_COLOR, cents: parts.reduce((left, { cents }) => less(left, cents), of(row.figures)) }]
}

/** How far from the average, as a colour: more spent is told as a warning and less as good news, once the month is over; and the other way round for what comes in. */
export const awayTone = (cents: number, side: Side, running: boolean) => {
  if (cents === 0 || (running && cents < 0)) return 'text-muted-foreground'
  return (cents > 0) === (side === 'income') ? 'text-income' : 'text-expense'
}
