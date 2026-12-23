import { useLedger, useTags } from '@/data/api'
import { TripsPage } from '@/pages/trips/page'
import { TagPage } from './tag-page'

/** One tag. They are all listed in Viatges, which is what is seen when there is none, or it is gone. */
export function TagsPage({ id }: { id?: string }) {
  const [{ data: ledger }, { data: view }] = [useLedger(), useTags()]
  const tag = view?.tags.find((row) => row.id === id)
  return ledger && view && tag ? <TagPage key={tag.id} ledger={ledger} view={view} tag={tag} /> : <TripsPage />
}
