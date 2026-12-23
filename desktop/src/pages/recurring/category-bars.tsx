import { IconTile, NO_COLOR } from '@/components/cells'
import { Bars } from '@/components/charts'
import type { CategoryMonth, Ledger } from '@/data/api'
import { iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { NONE } from '@/pages/movements/finding'
import { t } from '@/strings'

/** What each category's recurring expenses come to in the month: solid what is paid, pale what is still to be. Each opens its category. */
export function CategoryBars({ categories, ledger: { categoryOf } }: { categories: CategoryMonth[]; ledger: Ledger }) {
  const mixed = categories.some(({ paidCents }) => paidCents > 0) && categories.some(({ dueCents }) => dueCents > 0)
  const rows = categories.map(({ categoryId, paidCents, dueCents }) => {
    const category = categoryOf.get(categoryId)
    const color = category?.color ?? NO_COLOR
    return { key: categoryId ?? NONE, name: category?.name ?? t.noCategory, mark: <IconTile medium icon={iconOf(category?.icon)} color={color} />, color, done: Math.max(0, paidCents), toCome: dueCents }
  })
  return (
    <section className="min-w-0 @4xl:order-last">
      <div className="mb-2 flex items-center justify-between gap-4">
        <h2 className="font-medium">{t.recurring.byCategory}</h2>
        {mixed && (
          <div className="flex gap-4 text-xs text-muted-foreground">
            <span className="flex items-center gap-1.5"><span className="size-2.5 rounded-[3px] bg-muted-foreground" />{t.recurring.paid}</span>
            <span className="flex items-center gap-1.5"><span className="size-2.5 rounded-[3px] bg-muted-foreground/35" />{t.recurring.toPay}</span>
          </div>
        )}
      </div>
      <Bars label={t.recurring.byCategory} of={{ done: t.recurring.paid, toCome: t.recurring.toPay }} rows={rows} onOpen={(id) => go('categories', id)} />
    </section>
  )
}
