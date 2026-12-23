import type { KeyboardEvent, ReactNode } from 'react'
import { Ellipsis } from 'lucide-react'
import type { RowAction } from '@/components/data-table'
import { Button } from '@/components/ui/button'
import { ContextMenu, ContextMenuContent, ContextMenuItem, ContextMenuShortcut, ContextMenuTrigger } from '@/components/ui/context-menu'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuShortcut, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

// A menu lives in a portal, but its clicks still bubble to the card in React: they are not opening it.
const stop = (event: { stopPropagation: () => void }) => event.stopPropagation()

/**
 * One thing of a page with few of them, told at its ease: it opens on a click or Enter, and offers
 * [actions] on a right-click, from its ⋯, and by their keys while it has the focus. A [row] is one line of a list.
 */
export function ItemCard<T>({ of, label, actions, onOpen, row, className, children }: {
  of: T
  label: string
  actions: RowAction<T>[]
  onOpen: () => void
  row?: boolean
  className?: string
  children: ReactNode
}) {
  const run = (action: RowAction<T>) => action.run?.([of], () => {})
  const onKeyDown = (event: KeyboardEvent) => {
    if (event.target !== event.currentTarget) return
    if (event.key === 'Enter') return onOpen()
    const action = actions.find(({ keys }) => keys && keys.key === event.key && !!keys.ctrl === event.ctrlKey)
    if (action) { event.preventDefault(); run(action) }
  }
  return (
    <ContextMenu>
      <ContextMenuTrigger asChild>
        <div
          role="button"
          tabIndex={0}
          aria-label={label}
          onClick={onOpen}
          onKeyDown={onKeyDown}
          className={cn('group relative flex min-w-0 cursor-default text-left outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset', row ? 'items-center gap-3 border-b px-3 py-2.5 last:border-b-0 hover:bg-muted/50 data-[state=open]:bg-muted/50' : 'flex-col rounded-xl border bg-card p-4 hover:border-foreground/20 data-[state=open]:border-foreground/20', className)}
        >
          {children}
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="ghost" size="icon-sm" aria-label={t.table.rowMenu} title={t.table.rowMenu} onClick={stop} className={cn('text-muted-foreground opacity-0 group-hover:opacity-100 focus-visible:opacity-100 data-[state=open]:opacity-100', row ? 'shrink-0' : 'absolute top-3 right-3')}>
                <Ellipsis />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="w-auto min-w-44 whitespace-nowrap" onClick={stop}>
              {actions.map((action) => (
                <DropdownMenuItem key={action.label} variant={action.destructive ? 'destructive' : 'default'} onSelect={() => run(action)}>
                  <action.icon />{action.label}{action.keys && <DropdownMenuShortcut>{action.keys.label}</DropdownMenuShortcut>}
                </DropdownMenuItem>
              ))}
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      </ContextMenuTrigger>
      <ContextMenuContent className="min-w-56" onClick={stop}>
        {actions.map((action) => (
          <ContextMenuItem key={action.label} variant={action.destructive ? 'destructive' : 'default'} onSelect={() => run(action)}>
            <action.icon />{action.label}{action.keys && <ContextMenuShortcut>{action.keys.label}</ContextMenuShortcut>}
          </ContextMenuItem>
        ))}
      </ContextMenuContent>
    </ContextMenu>
  )
}
