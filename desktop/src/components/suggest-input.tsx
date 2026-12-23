import { useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { Input } from '@/components/ui/input'
import { Popover, PopoverAnchor, PopoverContent } from '@/components/ui/popover'
import { cn } from '@/lib/utils'

/** A text field that offers, as one types, what could be meant. Nothing is chosen until the arrows or the pointer do, so that what is typed always stands. */
export function SuggestInput({ id, value, onChange, suggestions, onPick }: { id: string; value: string; onChange: (value: string) => void; suggestions: { label: string; mark?: ReactNode }[]; onPick: (index: number) => void }) {
  const list = useId()
  const field = useRef<HTMLInputElement>(null)
  const [typing, setTyping] = useState(false)
  const [at, setAt] = useState(-1)
  const open = typing && suggestions.length > 0
  const close = () => { setTyping(false); setAt(-1) }
  const pick = (index: number) => { close(); onPick(index) }
  function onKeyDown(event: KeyboardEvent) {
    if (!open || event.ctrlKey || event.altKey) return
    // From the field itself to the last one, and around.
    const places = suggestions.length + 1
    if (event.key === 'ArrowDown') setAt((at + 2) % places - 1)
    else if (event.key === 'ArrowUp') setAt((at + 1 + places - 1) % places - 1)
    else if (event.key === 'Enter' && at >= 0) pick(at)
    else return
    event.preventDefault()
  }
  return (
    <Popover open={open} onOpenChange={(on) => { if (!on) close() }}>
      <PopoverAnchor asChild>
        <Input
          ref={field}
          id={id}
          autoComplete="off"
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={open}
          aria-controls={open ? list : undefined}
          aria-activedescendant={open && at >= 0 ? `${list}-${at}` : undefined}
          value={value}
          onChange={(event) => { setTyping(true); setAt(-1); onChange(event.target.value) }}
          onKeyDown={onKeyDown}
          onBlur={close}
        />
      </PopoverAnchor>
      <PopoverContent
        id={list}
        role="listbox"
        align="start"
        className="w-(--radix-popover-trigger-width) gap-0 p-1"
        onOpenAutoFocus={(event) => event.preventDefault()}
        onCloseAutoFocus={(event) => event.preventDefault()}
        onInteractOutside={(event) => { if (event.target === field.current) event.preventDefault() }}
        // The field keeps the keyboard.
        onMouseDown={(event) => event.preventDefault()}
      >
        {suggestions.map(({ label, mark }, index) => (
          <div key={label} id={`${list}-${index}`} role="option" aria-selected={index === at} onMouseMove={() => setAt(index)} onClick={() => pick(index)} className={cn('flex cursor-default items-center gap-2 rounded-sm px-2 py-1.5', index === at && 'bg-muted')}>
            {mark}<span className="truncate">{label}</span>
          </div>
        ))}
      </PopoverContent>
    </Popover>
  )
}
