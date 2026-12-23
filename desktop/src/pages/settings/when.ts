import { differenceInCalendarDays, format, parseISO } from 'date-fns'
import { shortDate, weekDay } from '@/lib/format'
import { t } from '@/strings'

/** An instant as one says it: «avui a les 21:14», «dl. 21 des. a les 20:47». */
export function when(instant: string) {
  const at = parseISO(instant)
  const ago = differenceInCalendarDays(new Date(), at)
  const day = format(at, 'yyyy-MM-dd')
  return t.settings.at(ago === 0 ? t.settings.today : ago === 1 ? t.settings.yesterday : `${weekDay(day)} ${shortDate(day)}`, format(at, 'H:mm'))
}
