import { useState } from 'react'
import { toast } from 'sonner'
import { Amount, PersonTile } from '@/components/cells'
import { FormDialog } from '@/components/form-parts'
import { Textarea } from '@/components/ui/textarea'
import type { PersonRow } from '@/data/api'
import { money, shortDate } from '@/lib/format'
import { personColor } from '@/lib/icons'
import { t } from '@/strings'
import { pendingTitle, Way } from './parts'

/** What is pending, to be sent to who it is with: each thing that is, and the total. What goes against the total is taken from it. */
function messageTo({ name, balanceCents, pending, creditCents, recurringCreditCents }: PersonRow) {
  const { message } = t.person
  const toward = Math.sign(balanceCents)
  const lines = pending.map((item) => {
    const left = money(item.remainingCents * toward)
    return `- ${shortDate(item.date)} ${pendingTitle(item, name)}: ${item.remainingCents === item.totalCents ? left : message.partial(left, money(item.totalCents * toward))}`
  })
  if (creditCents !== 0) lines.push(`- ${message.credit(money(creditCents * toward))}`)
  if (recurringCreditCents !== 0) lines.push(`- ${message.recurringCredit(money(recurringCreditCents * toward))}`)
  return [(balanceCents > 0 ? message.owed : message.owe)(name), lines.join('\n'), message.total(money(Math.abs(balanceCents)))].join('\n\n')
}

/** The message before it is copied, to be read and changed. */
export function MessageDialog({ person, onClose }: { person: PersonRow; onClose: () => void }) {
  const [written] = useState(() => messageTo(person))
  const [text, setText] = useState(written)
  const copy = () => { navigator.clipboard.writeText(text).then(() => { toast(t.person.message.copied); onClose() }, () => { toast.error(t.failure.copy) }) }
  const title = t.person.message.title(person.name)
  return (
    <FormDialog
      title={title}
      tint={personColor(person)}
      head={
        <div className="flex items-center gap-4 pr-8">
          <PersonTile medium name={person.name} color={personColor(person)} />
          <div className="min-w-0">
            <p className="truncate text-base font-medium">{title}</p>
            <p className="flex items-center gap-1.5 tabular-nums"><Way cents={person.balanceCents} /><Amount cents={Math.abs(person.balanceCents)} /></p>
          </div>
        </div>
      }
      submitLabel={t.person.message.copy}
      changed={text !== written}
      onSubmit={copy}
      onClose={onClose}
    >
      <div className="grid gap-1.5 pl-10">
        <Textarea autoFocus aria-label={title} aria-describedby="message-help" className="max-h-80 rounded-2xl rounded-br-sm border-transparent bg-income/15 px-4 py-3 dark:bg-income/15" value={text} onChange={(event) => setText(event.target.value)} />
        <p id="message-help" className="text-right text-xs text-muted-foreground">{t.person.message.help}</p>
      </div>
    </FormDialog>
  )
}
