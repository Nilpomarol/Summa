import type { ReactNode } from 'react'
import type { LucideIcon } from 'lucide-react'
import { FormField } from '@/components/form-parts'
import { Field, FieldTitle } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { entityColors } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

type Look = {
  color: string | null
  /** For what is told by an icon too. */
  icons?: Record<string, LucideIcon>
  icon?: string | null
  onIcon?: (key: string) => void
  onColor: (color: string) => void
}

/** The head of a form about one thing: its tile, which opens its appearance, and its name, where the form starts. */
export function AppearanceHead({ tile, name, onName, error, ...look }: Look & { tile: ReactNode; name: string; onName: (name: string) => void; error?: string }) {
  return (
    <div className="flex items-center gap-4 pr-8">
      <Popover>
        <PopoverTrigger asChild>
          <button type="button" aria-label={t.create.appearance} title={t.create.appearance} className="rounded-xl outline-none hover:opacity-90 focus-visible:ring-3 focus-visible:ring-ring">{tile}</button>
        </PopoverTrigger>
        <PopoverContent align="start" className="w-96 gap-4 p-4"><Appearance {...look} /></PopoverContent>
      </Popover>
      <div className="min-w-0 flex-1">
        <FormField label={t.create.name} htmlFor="name" error={error}>
          <Input id="name" autoFocus autoComplete="off" aria-invalid={Boolean(error)} className="bg-background text-base font-medium" value={name} onChange={(event) => onName(event.target.value)} />
        </FormField>
      </div>
    </div>
  )
}

/** How something is told apart: one of the app's colours, and an icon among [icons]. */
export function Appearance({ icons, icon, color, onIcon, onColor }: Look) {
  return (
    <>
      <Choices label={t.create.color}>
        {entityColors.map((option) => (
          <Choice key={option} label={option} chosen={option === color} onChoose={() => onColor(option)}>
            <span className="size-5 rounded-full" style={{ background: option }} />
          </Choice>
        ))}
      </Choices>
      {icons && (
        <Choices label={t.create.icon}>
          {Object.entries(icons).map(([key, Icon]) => (
            <Choice key={key} label={key} chosen={key === icon} onChoose={() => onIcon?.(key)}><Icon className="size-4" /></Choice>
          ))}
        </Choices>
      )}
    </>
  )
}

const Choices = ({ label, children }: { label: string; children: ReactNode }) => (
  <Field>
    <FieldTitle>{label}</FieldTitle>
    <div role="group" aria-label={label} className="grid grid-cols-12 gap-1">{children}</div>
  </Field>
)

const Choice = ({ label, chosen, onChoose, children }: { label: string; chosen: boolean; onChoose: () => void; children: ReactNode }) => (
  <button
    type="button"
    aria-label={label}
    aria-pressed={chosen}
    onClick={onChoose}
    className={cn('flex aspect-square items-center justify-center rounded-md text-muted-foreground outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring', chosen && 'bg-muted text-foreground ring-2 ring-primary')}
  >
    {children}
  </button>
)
