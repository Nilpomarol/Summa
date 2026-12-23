import { Consequences, DeleteDialog } from '@/components/delete-dialog'
import { openTag, useArchiveTag, type Ledger, type TagsView } from '@/data/api'
import { useEditing } from '@/hooks/use-editing'
import { money } from '@/lib/format'
import { t } from '@/strings'
import { TagTile } from './parts'
import { TagFormDialog } from './tag-form'

export const useTagActions = (ledger: Ledger, view: TagsView) => useEditing({
  open: openTag,
  form: (opened, close) => <TagFormDialog ledger={ledger} view={view} opened={opened} onClose={close} />,
  archive: useArchiveTag().mutateAsync,
  texts: { ...t.tag, deleteTitle: t.common.delete },
  question: (id, remove, close) => {
    const tag = view.tags.find((row) => row.id === id)!
    const trips = tag.trips.filter(({ trip }) => trip !== null)
    return (
      <DeleteDialog tile={<TagTile tag={tag} medium />} title={t.tag.deleteTitle(tag.name)} body={t.tag.deleteBody} onConfirm={remove} onClose={close}>
        <Consequences>
          {tag.movements === 0 ? t.tag.deleteUnused : t.tag.deleteMovements(tag.movements)}
          {trips.length > 0 && t.tag.deleteTrips(trips.length, money(trips.reduce((sum, { cents }) => sum + cents, 0)))}
        </Consequences>
      </DeleteDialog>
    )
  },
})
