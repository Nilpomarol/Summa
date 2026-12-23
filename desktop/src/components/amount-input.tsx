import { useLayoutEffect, useReducer, useRef, type ChangeEvent } from 'react'
import { groupedAmount, inputCents, parseCents, typedAmount } from '@/lib/format'

/** An amount typed in place as the form's leading figure, grouped as it is typed. */
export function AmountInput({ id, label, value, onChange, invalid, autoFocus = true }: { id: string; label: string; value: string; onChange: (value: string) => void; invalid?: boolean; autoFocus?: boolean }) {
  const field = useRef<HTMLInputElement>(null)
  /** How many characters stand before the caret, leaving out the dots, which come and go. */
  const caret = useRef<number | null>(null)
  const [, redraw] = useReducer((times: number) => times + 1, 0)
  const shown = groupedAmount(value)

  useLayoutEffect(() => {
    if (caret.current === null) return
    let at = 0
    for (let left = caret.current; left > 0 && at < shown.length; at++) if (shown[at] !== '.') left--
    field.current?.setSelectionRange(at, at)
    caret.current = null
  })

  function type({ target, nativeEvent }: ChangeEvent<HTMLInputElement>) {
    const { data, inputType } = nativeEvent as InputEvent
    const end = target.selectionStart ?? target.value.length
    // A point that is typed is the decimal comma; the dots already there only group.
    const text = data === '.' ? `${target.value.slice(0, end - 1)},${target.value.slice(end)}` : target.value
    // What arrives in one go, as when pasted, has points of its own to be read.
    const whole = !inputType?.startsWith('delete') && data?.length !== 1
    const cents = whole ? parseCents(text) : null
    const next = whole ? cents && inputCents(cents) : typedAmount(text)
    const before = text.slice(0, end).replaceAll('.', '').length
    caret.current = next === null ? before - (data?.length ?? 0) : whole ? (next || '').length : before
    if (next === null) redraw()
    else onChange(next || '')
  }

  return (
    <label htmlFor={id} className="flex cursor-text items-baseline text-[32px] leading-9 font-semibold tracking-tight tabular-nums">
      <input
        ref={field}
        id={id}
        autoFocus={autoFocus}
        aria-label={label}
        aria-invalid={invalid}
        inputMode="decimal"
        autoComplete="off"
        placeholder="0,00"
        value={shown}
        onChange={type}
        className="field-sizing-content min-w-4 shrink bg-transparent outline-none placeholder:text-current placeholder:opacity-45"
      />
      <span className={value ? 'shrink-0' : 'shrink-0 opacity-45'}>&nbsp;€</span>
    </label>
  )
}
