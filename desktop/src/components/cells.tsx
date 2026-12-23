import type { ReactNode } from 'react'
import type { LucideIcon } from 'lucide-react'
import type { Option } from '@/components/option-picker'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import type { Category } from '@/data/api'
import { money } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'

/** For what has no colour of its own. */
export const NO_COLOR = '#9a968c'

/** What something is, as an icon on a tile of its own colour: white, or dark on the theme's colours, which are pale in dark. */
export function IconTile({ icon, color, large, medium }: { icon: LucideIcon; color: string; /** At the head of a form or a page about one thing. */ large?: boolean; /** In a row of two lines. */ medium?: boolean }) {
  const Icon = icon
  return (
    <span className={cn('flex shrink-0 items-center justify-center transition-colors', color.startsWith('var(') ? 'text-background' : 'text-white', large ? 'size-14 rounded-xl' : medium ? 'size-8 rounded-lg' : 'size-5 rounded-[5px]')} style={{ background: color }}>
      <Icon className={large ? 'size-7' : medium ? 'size-4.5' : 'size-3'} strokeWidth={large ? 1.75 : medium ? 2 : 2.25} />
    </span>
  )
}

/** A person, by the first letter of their name. */
export const PersonTile = ({ name, color, large, medium }: { name: string; color: string; large?: boolean; medium?: boolean }) => (
  <span aria-hidden className={cn('flex shrink-0 items-center justify-center rounded-full font-semibold text-white transition-colors', large ? 'size-14 text-2xl' : medium ? 'size-9 text-base' : 'size-5 text-[11px]')} style={{ background: color }}>
    {name.trim().charAt(0).toUpperCase() || '?'}
  </span>
)

/** A name on a pale tint of its own colour: the one place a table carries colour besides its icons. */
export function TintTag({ color, children }: { color: string; children: ReactNode }) {
  return (
    <span
      className="truncate rounded-[5px] px-1.5 py-0.5 text-xs"
      style={{ background: `color-mix(in oklab, ${color} 14%, var(--background))`, color: `color-mix(in oklab, ${color} 55%, var(--foreground))` }}
    >
      {children}
    </span>
  )
}

/** A name behind a dot of its own colour. */
export function DotName({ color, children }: { color: string; children: ReactNode }) {
  return (
    <span className="flex min-w-0 items-center gap-1.5">
      <span className="size-2 shrink-0 rounded-full" style={{ background: color }} />
      <span className="truncate">{children}</span>
    </span>
  )
}

/** A small sign that says what it means under the pointer. */
export function Marker({ icon: Icon, label, className }: { icon: LucideIcon; label: string; className?: string }) {
  return (
    <Tooltip>
      <TooltipTrigger asChild><span role="img" aria-label={label} className={cn('shrink-0', className)}><Icon className="size-3.5" /></span></TooltipTrigger>
      <TooltipContent>{label}</TooltipContent>
    </Tooltip>
  )
}

/** How much of something there is, as a bar, and paler what is [toCome]; red once it is [over] what it can be; on a card of a [color], in it. */
export const Meter = ({ basisPoints, toCome = 0, over, color, className }: { basisPoints: number; toCome?: number; over?: boolean; color?: string; className?: string }) => (
  <span className={cn('flex h-1.5 flex-1 gap-0.5 overflow-hidden rounded-full', color ? 'bg-foreground/12' : 'bg-accent', className)}>
    <span className={cn('h-full shrink-0 rounded-full', over ? 'bg-destructive' : 'bg-muted-foreground')} style={{ width: `${Math.max(0, Math.min(100, basisPoints / 100))}%`, backgroundColor: over ? undefined : color }} />
    {toCome > 0 && <span className="h-full rounded-full opacity-40" style={{ width: `${Math.min(100, toCome / 100)}%`, backgroundColor: color ?? 'var(--muted-foreground)' }} />}
  </span>
)

/** Plain text in a cell; what does not fit is told under the pointer. */
export const TextCell = ({ children }: { children: string | null | undefined }) =>
  children ? <span className="truncate text-muted-foreground" title={children}>{children}</span> : null

/** Money, all of it in one style. */
export const Amount = ({ cents, signed, className }: { cents: number; signed?: boolean; className?: string }) => <span className={className}>{money(cents, signed)}</span>

type Identified = { id: string; name: string; color?: string | null; icon?: string | null }

/** Things as choices for a filter, a form or a menu, each with its own mark. */
export const optionsOf = (list: Identified[]): Option[] => list.map(({ id, name, color, icon }) => ({
  value: id,
  label: name,
  mark: icon !== undefined ? <IconTile icon={iconOf(icon)} color={color ?? NO_COLOR} /> : color ? <span className="size-2 shrink-0 rounded-full" style={{ background: color }} /> : undefined,
}))

/**
 * Categories as choices, each with the ones inside it under it. For a movement ([leaves]), one that
 * has others inside only heads them, as on the phone.
 */
export function categoryOptions(categories: Category[], leaves = false): Option[] {
  const ids = new Set(categories.map(({ id }) => id))
  return categories.filter(({ parentId }) => !parentId || !ids.has(parentId)).flatMap((top) => {
    const inside = optionsOf(categories.filter(({ parentId }) => parentId === top.id))
    return [{ ...optionsOf([top])[0], heading: leaves && inside.length > 0 }, ...inside.map((option) => ({ ...option, within: top.name }))]
  })
}
