import type { ReactNode } from 'react'
import { ChevronDown } from 'lucide-react'
import { Collapsible } from 'radix-ui'
import { cn } from '@/lib/utils'

/** A row that opens to what is inside it, sliding. Its [head] places the arrow that tells whether it is open. */
export function Fold({ open, onOpenChange, head, title, className, headClassName, children }: { open: boolean; onOpenChange: (open: boolean) => void; head: (arrow: ReactNode) => ReactNode; title?: string; className?: string; headClassName?: string; children: ReactNode }) {
  return (
    <Collapsible.Root open={open} onOpenChange={onOpenChange} className={className}>
      <Collapsible.Trigger title={title} className={headClassName}>{head(<ChevronDown className={cn('size-3.5 shrink-0 text-foreground/60 transition-transform duration-120 motion-reduce:transition-none', !open && '-rotate-90')} />)}</Collapsible.Trigger>
      {/* Wider than what it holds, so the rows inside that reach past it are not cut. */}
      <Collapsible.Content className="-mx-2 overflow-hidden px-2 [--tw-animation-duration:120ms] data-[state=closed]:animate-collapsible-up data-[state=open]:animate-collapsible-down motion-reduce:animate-none!">{children}</Collapsible.Content>
    </Collapsible.Root>
  )
}
