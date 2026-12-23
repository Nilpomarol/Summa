import { IconTile, NO_COLOR } from '@/components/cells'
import type { TagRow } from '@/data/api'
import { iconOf } from '@/lib/icons'
import { t } from '@/strings'

export const TagTile = ({ tag: { icon, color }, ...size }: { tag: TagRow; large?: boolean; medium?: boolean }) => <IconTile {...size} icon={iconOf(icon)} color={color ?? NO_COLOR} />

/** Where it can be used. */
export const scopeOf = ({ tripName, tripType }: TagRow) => (tripName ? t.tag.onlyOn(tripName) : tripType ? t.tag.ofType(t.tag.type[tripType]) : t.tag.global)
