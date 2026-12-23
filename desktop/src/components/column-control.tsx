import { Columns3 } from 'lucide-react'
import { OrderPopover } from '@/components/order-popover'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** Which of a table's columns show and in what order. The table follows a column while it is being dragged. */
export function ColumnControl({ columns, onToggle, onOrder, onReset }: {
  columns: { id: string; label: string; visible: boolean }[]
  onToggle: (id: string, visible: boolean) => void
  onOrder: (ids: string[]) => void
  onReset: () => void
}) {
  return (
    <OrderPopover
      button={<Button variant="ghost" size="sm" className="text-muted-foreground" aria-label={t.table.columns} title={t.table.columns}><Columns3 /><span className="@max-3xl:hidden">{t.table.columns}</span></Button>}
      onOrder={onOrder}
      items={columns.map(({ id, label, visible }) => ({
        id,
        label,
        content: (
          <label className="flex h-full flex-1 cursor-[inherit] items-center justify-between gap-2">
            <span className={cn(!visible && 'text-muted-foreground')}>{label}</span>
            <Checkbox checked={visible} onCheckedChange={(on) => onToggle(id, on === true)} />
          </label>
        ),
      }))}
    >
      <Button variant="ghost" size="sm" className="mt-1 justify-start rounded-t-none border-t font-normal" onClick={onReset}>{t.table.reset}</Button>
    </OrderPopover>
  )
}
