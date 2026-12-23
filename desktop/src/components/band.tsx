import type { CSSProperties, ReactNode } from 'react'
import type { LucideIcon } from 'lucide-react'
import { cn } from '@/lib/utils'

const TONES = {
  good: ['var(--income)', 'text-income'],
  warn: ['var(--chart-4)', 'text-alert'],
  plain: ['var(--transfer)', 'text-foreground/75'],
} as const

/** How something stands, in words and by its colour, and what can be done about it; [aside] shows more of it, and [foot] has its choices. */
export function Band({ tone, icon: Icon, title, body, actions, aside, foot, className }: {
  tone: keyof typeof TONES
  icon: LucideIcon
  title: string
  body?: ReactNode
  actions: ReactNode
  aside?: ReactNode
  foot?: ReactNode
  className?: string
}) {
  const [tint, ink] = TONES[tone]
  return (
    <section
      className={cn('grid grid-cols-1 content-between gap-x-10 gap-y-5 rounded-xl border p-5', aside && '@3xl:grid-cols-2', className)}
      style={{ background: 'color-mix(in oklab, var(--tint) 14%, var(--card))', '--tint': tint } as CSSProperties}
    >
      <div className="grid content-start gap-4">
        <div className="flex gap-4">
          <span className={cn('grid size-12 shrink-0 place-items-center rounded-xl bg-[color-mix(in_oklab,var(--tint)_24%,var(--card))]', ink)}><Icon className="size-6" /></span>
          <div><h2 className="text-lg font-semibold">{title}</h2><p className="text-muted-foreground">{body}</p></div>
        </div>
        <div className="flex flex-wrap gap-2">{actions}</div>
      </div>
      {aside}
      {foot && <div className="grid grid-cols-1 items-center gap-x-10 gap-y-3 border-t border-foreground/12 pt-4 @3xl:col-span-full @3xl:grid-cols-2">{foot}</div>}
    </section>
  )
}
