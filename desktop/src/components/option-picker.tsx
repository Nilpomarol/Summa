import { useState, type ReactNode } from 'react'
import { Plus } from 'lucide-react'
import { Command, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList } from '@/components/ui/command'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { plainText } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

export type Option = {
  value: string
  label: string
  mark?: ReactNode
  /** The name of the one it goes under. */
  within?: string
  /** Only there for the ones under it, not to be chosen. */
  heading?: boolean
}

/** Making one that is not in the list yet, starting from what was searched for. */
export type Creation = { label: string; run: (name: string) => void }

/** The keys work in a list as soon as it shows; the search field in it, if any, has them first. */
const takeFocus = (list: HTMLElement | null) => (list?.querySelector('input') ?? list)?.focus({ preventScroll: true })

/** A list to choose from, with its own search: in the filters, the forms and the bar over a selection. */
export function OptionList({ options, selected, onSelect, create }: { options: Option[]; selected: string[]; onSelect: (value: string) => void; create?: Creation }) {
  const [search, setSearch] = useState('')
  const name = search.trim()
  /** One is found by the name it goes under too, and a heading by what it has under it. */
  const words = ({ label, within, heading }: Option) => [label, within ?? '', ...(heading ? options.filter((option) => option.within === label).map((option) => option.label) : [])]
  return (
    <Command ref={takeFocus} filter={(_, sought, keywords) => (plainText(keywords?.join(' ') ?? '').includes(plainText(sought)) ? 1 : 0)}>
      {(options.length > 7 || create) && <CommandInput value={search} onValueChange={setSearch} placeholder={t.common.search} />}
      <CommandList>
        {!create && <CommandEmpty>{t.common.noResults}</CommandEmpty>}
        <CommandGroup>
          {options.map((option) => (
            <CommandItem
              key={option.value}
              value={option.value}
              keywords={words(option)}
              disabled={option.heading}
              data-checked={selected.includes(option.value)}
              className={cn(option.within && 'pl-7', option.heading && 'text-muted-foreground data-[disabled=true]:opacity-100')}
              onSelect={() => onSelect(option.value)}
            >
              {option.mark}
              <span className="flex-1 truncate">{option.label}</span>
            </CommandItem>
          ))}
        </CommandGroup>
        {create && (
          <CommandGroup forceMount className="border-t">
            <CommandItem forceMount value="create" onSelect={() => create.run(name)}>
              <Plus />
              <span className="flex-1 truncate">{create.label}{name && `: ${name}`}</span>
            </CommandItem>
          </CommandGroup>
        )}
      </CommandList>
    </Command>
  )
}

/** The same list behind a button, closing once one is chosen; [more] is what else there is to choose from, under it. */
export function OptionPicker({ options, selected, onSelect, create, more, side, children }: {
  options: Option[]
  selected: string[]
  onSelect: (value: string) => void
  create?: Creation
  more?: (close: () => void) => ReactNode
  side?: 'top' | 'bottom'
  children: ReactNode
}) {
  const [open, setOpen] = useState(false)
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>{children}</PopoverTrigger>
      <PopoverContent
        side={side}
        align="start"
        className="w-60 gap-0 p-0"
        onOpenAutoFocus={(event) => { event.preventDefault(); takeFocus((event.currentTarget as HTMLElement).querySelector('[cmdk-root]')) }}
      >
        <OptionList
          options={options}
          selected={selected}
          onSelect={(value) => { setOpen(false); onSelect(value) }}
          create={create && { ...create, run: (name) => { setOpen(false); create.run(name) } }}
        />
        {more?.(() => setOpen(false))}
      </PopoverContent>
    </Popover>
  )
}
