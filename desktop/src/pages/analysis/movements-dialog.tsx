import { List } from 'lucide-react'
import { Amount } from '@/components/cells'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useAnalysisMovements, type AnalysisMovementsInput, type Ledger } from '@/data/api'
import { shortDate } from '@/lib/format'
import { MovementName } from '@/pages/movements/columns'
import { cn } from '@/lib/utils'
import { daysOf, NONE, openInMovements, type Asked } from '@/pages/movements/finding'
import { t } from '@/strings'
import { Line, Nothing } from './parts'
import { nameOfPeriod } from './period'

/** The same in Moviments, where more can be done with them; none when its filters cannot say it. What is spent on a trip is the trip's here, whatever its category. */
function askedOf(ledger: Ledger, { period, accountId, key, income }: AnalysisMovementsInput): Asked | null {
  const [kind, id = NONE] = key?.split(':') ?? []
  // Only what is right in a category, and Moviments brings the ones inside it.
  if (kind === 'inside' && ledger.categories.some(({ parentId }) => parentId === id)) return null
  return {
    type: income ? 'income' : 'expense',
    filters: {
      date: daysOf(period),
      ...(accountId && { account: { values: [accountId] } }),
      ...(kind === 'trip' ? { trip: { values: [id] } } : kind && { category: { values: [id] }, ...(!income && { trip: { values: [NONE] } }) }),
    },
  }
}

/** What a figure is made of, the last first; each opens to be read in full or corrected. */
export function MovementsDialog({ ledger, title, of, onOpen, onClose }: { ledger: Ledger; title: string; of: AnalysisMovementsInput; onOpen: (id: string) => void; onClose: () => void }) {
  const { data: movements, isError } = useAnalysisMovements(of)
  const asked = askedOf(ledger, of)
  return (
    <Dialog open onOpenChange={(open) => { if (!open) onClose() }}>
      <DialogContent className="flex max-h-[80vh] flex-col sm:max-w-lg">
        <DialogHeader>
          <DialogTitle className="pr-8">{title}</DialogTitle>
          <DialogDescription className="flex justify-between"><span>{nameOfPeriod(of.period)}</span>{movements && <Amount cents={movements.reduce((sum, { cents }) => sum + cents, 0)} className="font-semibold text-foreground tabular-nums" />}</DialogDescription>
        </DialogHeader>
        <div className={cn('-mx-2 overflow-y-auto px-2', !movements && 'min-h-24')}>
          {isError && <Nothing>{t.failure.loadBody}</Nothing>}
          {movements?.map(({ id, cents }) => {
            const movement = ledger.movements.find((one) => one.id === id)
            return movement && <Line key={id} onOpen={() => onOpen(id)}><span className="w-16 shrink-0 text-muted-foreground">{shortDate(movement.date)}</span><span className="min-w-0 flex-1"><MovementName movement={movement} ledger={ledger} /></span><Amount cents={cents} className="font-medium" /></Line>
          })}
        </div>
        {asked && <DialogFooter><Button variant="outline" onClick={() => openInMovements(asked)}><List />{t.movement.see}</Button></DialogFooter>}
      </DialogContent>
    </Dialog>
  )
}
