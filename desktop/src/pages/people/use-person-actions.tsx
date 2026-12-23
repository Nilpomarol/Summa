import { useState } from 'react'
import { Handshake, List, MessageSquareText } from 'lucide-react'
import { toast } from 'sonner'
import { PersonTile } from '@/components/cells'
import { ChoiceDialog } from '@/components/choice-dialog'
import type { RowAction } from '@/components/data-table'
import { openPerson, openSettlement, useArchivePerson, type Ledger, type PersonRow, type SettlementView } from '@/data/api'
import { useEditing } from '@/hooks/use-editing'
import { money } from '@/lib/format'
import { freeColor, personColor } from '@/lib/icons'
import { t } from '@/strings'
import { openInMovements } from '@/pages/movements/finding'
import { MessageDialog } from './message-dialog'
import { PersonFormDialog } from './person-form'
import { SettlementDialog } from './settlement-form'

type Open = { what: 'settlement'; opened: SettlementView } | { what: 'message'; person: PersonRow }

/** What is done to people, from their list and from the page of each, with the [dialogs] to put in it. */
export function usePersonActions(ledger: Ledger, people: PersonRow[]) {
  const [open, setOpen] = useState<Open | null>(null)
  const close = () => setOpen(null)
  const settle = (person: PersonRow) => { openSettlement(person.id).then((opened) => setOpen({ what: 'settlement', opened }), () => { toast.error(t.failure.loadBody) }) }
  const tell = (person: PersonRow) => setOpen({ what: 'message', person })
  const { create, actions: editing, dialogs } = useEditing({
    open: openPerson,
    // A new one starts with a colour no one else has.
    form: (opened, done) => <PersonFormDialog opened={opened.id ? opened : { ...opened, color: freeColor(people) }} onClose={done} />,
    archive: useArchivePerson().mutateAsync,
    texts: t.person,
    question: (id, remove, done) => {
      const person = people.find((one) => one.id === id)
      if (!person) return null
      const { balanceCents } = person
      const amount = money(Math.abs(balanceCents))
      return (
        <ChoiceDialog
          tile={<PersonTile medium name={person.name} color={personColor(person)} />}
          title={t.person.deleteNamed(person.name)}
          body={balanceCents > 0 ? t.person.deleteOwed(amount) : balanceCents < 0 ? t.person.deleteOwes(amount) : t.person.deleteBody}
          choices={[
            { label: t.common.delete, run: remove, variant: 'destructive' },
            ...(balanceCents === 0 ? [] : [{ label: t.person.settleFirst, run: () => { done(); settle(person) } }]),
          ]}
          onClose={done}
        />
      )
    },
  })
  return {
    create,
    settle,
    tell,
    actions: (person: PersonRow): RowAction<PersonRow>[] => [
      ...(person.balanceCents === 0 ? [] : [
        { label: person.balanceCents > 0 ? t.person.settle : t.person.pay, icon: Handshake, run: () => settle(person) },
        { label: t.person.tell, icon: MessageSquareText, run: () => tell(person) },
      ]),
      { label: t.movement.see, icon: List, run: () => openInMovements({ filters: { people: { values: [person.id] } } }) },
      ...editing<PersonRow>(person.id),
    ],
    dialogs: (
      <>
        {dialogs}
        {open?.what === 'settlement' && <SettlementDialog ledger={ledger} opened={open.opened} onClose={close} />}
        {open?.what === 'message' && <MessageDialog person={open.person} onClose={close} />}
      </>
    ),
  }
}
