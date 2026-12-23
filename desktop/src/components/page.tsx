import { Fragment, useRef, type ReactNode } from 'react'
import { ChevronRight, Search, X } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { Empty, EmptyDescription, EmptyHeader, EmptyTitle } from '@/components/ui/empty'
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group'
import { Kbd } from '@/components/ui/kbd'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** The top of every page, in one line: its name, the ways of looking at it, and what can be done on it. One about a single thing has its [icon], after the pages it is [within]. */
export function PageHeader({ title, icon, within, count, tabs, children }: { title: string; icon?: ReactNode; within?: { label: string; onOpen: () => void }[]; /** How many are in sight, told as [label]. */ count?: { of: number; label: string }; tabs?: ReactNode; children?: ReactNode }) {
  return (
    <header className="@container flex h-12 shrink-0 items-center gap-2 border-b px-4">
      {within?.map(({ label, onOpen }) => (
        <Fragment key={label}>
          <Button variant="ghost" size="sm" className="-ml-2 text-muted-foreground" onClick={onOpen}>{label}</Button>
          <ChevronRight className="-mx-1 size-3.5 shrink-0 text-muted-foreground" />
        </Fragment>
      ))}
      {icon}
      <h1 className="truncate text-[15px] font-semibold">{title}</h1>
      {count && <span className="min-w-7 text-muted-foreground tabular-nums @max-3xl:hidden" title={count.label}><span aria-hidden>{count.of}</span><span className="sr-only">{count.label}</span></span>}
      {tabs}
      <span className="flex-1" />
      {children}
    </header>
  )
}

/** The ways of looking at a page, for its header. */
export const PageTabs = <V extends string>(props: { label: string; options: readonly { value: V; label: string; color?: string }[]; value: V; onChange: (value: V) => void }) =>
  <div className="@xl:ml-2"><Segmented tabs {...props} /></div>

export type Search = { value: string; onChange: (value: string) => void }

/** A page's search field, where Ctrl+F goes; Escape empties it and then leaves it. */
export function PageSearch({ value, onChange, className }: Search & { className?: string }) {
  const field = useRef<HTMLInputElement>(null)
  useHotkeys('ctrl+f', () => field.current?.select(), { preventDefault: true, enableOnFormTags: true })
  return (
    <InputGroup className={cn('@container w-64 min-w-20 shrink-[9999]', className)}>
      <InputGroupAddon><Search /></InputGroupAddon>
      <InputGroupInput
        ref={field}
        placeholder={t.common.search}
        aria-label={t.common.search}
        value={value}
        onChange={(event) => onChange(event.target.value)}
        onKeyDown={(event) => { if (event.key === 'Escape') { if (value) onChange(''); else field.current?.blur() } }}
      />
      <InputGroupAddon align="inline-end">
        {value ? <InputGroupButton size="icon-xs" aria-label={t.common.clear} onClick={() => onChange('')}><X /></InputGroupButton> : <Kbd className="@max-[10rem]:hidden">Ctrl F</Kbd>}
      </InputGroupAddon>
    </InputGroup>
  )
}

export function EmptyState({ title, body, children }: { title: string; body?: string; children?: ReactNode }) {
  return (
    <Empty>
      <EmptyHeader>
        <EmptyTitle>{title}</EmptyTitle>
        {body && <EmptyDescription>{body}</EmptyDescription>}
      </EmptyHeader>
      {children}
    </Empty>
  )
}
