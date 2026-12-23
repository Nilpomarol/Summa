import { Tabs } from 'radix-ui'
import { cn } from '@/lib/utils'

/**
 * One of a few things, all in sight, with a mark that slides to the chosen one: a pill in the brand's
 * colour or in the option's own. Nothing is chosen while [value] is null.
 */
export function Segmented<Value extends string>({ id, label, options, value, onChange, tabs }: {
  id?: string
  label: string
  options: readonly { value: Value; label: string; color?: string }[]
  value: Value | null
  onChange: (value: Value) => void
  /** Ways of looking at a page: as wide as its names, and automatic under the arrow keys. */
  tabs?: boolean
}) {
  const chosen = options.find((option) => option.value === value)
  return (
    <Tabs.Root activationMode={tabs ? 'automatic' : 'manual'} value={value ?? ''} onValueChange={(next) => onChange(next as Value)} className={tabs ? undefined : 'w-full'}>
      {/* The mark is placed by the chosen tab itself (CSS anchor), so nothing is measured here. */}
      <Tabs.List
        id={id}
        aria-label={label}
        tabIndex={-1}
        // Radix gives a pressed tab the focus itself, which the browser takes for the keyboard's: its ring is only for that.
        onPointerDown={({ currentTarget }) => { currentTarget.dataset.pressed = '' }}
        onKeyDown={({ currentTarget }) => { delete currentTarget.dataset.pressed }}
        onBlur={({ currentTarget, relatedTarget }) => { if (!currentTarget.contains(relatedTarget)) delete currentTarget.dataset.pressed }}
        className={cn('group/segmented relative isolate flex rounded-lg bg-foreground/8 p-[3px] outline-none [anchor-scope:--chosen]', tabs ? 'h-8' : 'h-9')}
      >
        {options.map((option) => (
          <Tabs.Trigger
            key={option.value}
            value={option.value}
            className={cn(
              'min-w-0 truncate rounded-md text-[13px] font-medium text-foreground/75 transition-colors outline-none not-data-active:hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring group-data-pressed/segmented:focus-visible:ring-0 data-active:[anchor-name:--chosen]',
              tabs ? 'px-3' : 'flex-1 px-1',
              option.color ? 'data-active:text-background' : 'data-active:text-primary-foreground',
            )}
          >
            {option.label}
          </Tabs.Trigger>
        ))}
        {chosen && (
          <span
            aria-hidden
            className={cn(
              'absolute left-[anchor(left)] -z-1 w-[anchor-size(width)] duration-250 ease-out [position-anchor:--chosen] motion-reduce:transition-none',
              'transition-[left,width,background-color]',
              'inset-y-[3px] rounded-md bg-primary shadow-sm',
            )}
            style={{ background: chosen.color }}
          />
        )}
      </Tabs.List>
    </Tabs.Root>
  )
}
