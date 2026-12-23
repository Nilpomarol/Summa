import { Ellipsis } from 'lucide-react'
import type { RowAction } from '@/components/data-table'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { t } from '@/strings'

/** In the header of a page about one thing, what its row in the list offers. */
export const PageMenu = <T,>({ of, actions }: { of: T; actions: RowAction<T>[] }) => (
  <DropdownMenu>
    <DropdownMenuTrigger asChild><Button variant="outline" size="icon" aria-label={t.table.rowMenu} title={t.table.rowMenu}><Ellipsis /></Button></DropdownMenuTrigger>
    <DropdownMenuContent align="end" className="w-auto min-w-44 whitespace-nowrap">
      {actions.map(({ label, icon: Icon, destructive, run }) => (
        <DropdownMenuItem key={label} variant={destructive ? 'destructive' : 'default'} onSelect={() => run?.([of], () => {})}><Icon />{label}</DropdownMenuItem>
      ))}
    </DropdownMenuContent>
  </DropdownMenu>
)
