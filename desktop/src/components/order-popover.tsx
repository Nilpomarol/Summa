import { useState, type ReactNode } from 'react'
import { closestCenter, DndContext, KeyboardSensor, PointerSensor, useSensor, useSensors, type Announcements, type DragOverEvent } from '@dnd-kit/core'
import { arrayMove, SortableContext, sortableKeyboardCoordinates, useSortable, verticalListSortingStrategy } from '@dnd-kit/sortable'
import { GripVertical } from 'lucide-react'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

export type OrderItem = { id: string; label: string; content: ReactNode; /** Keeps its place. */ fixed?: boolean }

/** Some things to be put in order by dragging them, behind a button. What they order can follow while one is dragged. */
export function OrderPopover({ button, items, onOrder, onDone, children }: {
  button: ReactNode
  items: OrderItem[]
  /** The order so far, at every step of a drag and when it is given up. */
  onOrder: (ids: string[]) => void
  /** The order one was dropped in. */
  onDone?: (ids: string[]) => void
  /** Under the list. */
  children?: ReactNode
}) {
  /** The order before the drag under way: the list moves from it, and goes back to it if given up. */
  const [before, setBefore] = useState<string[] | null>(null)
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 4 } }),
    useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }),
  )
  const ids = items.map(({ id }) => id)
  const listed = before ?? ids
  const move = ({ active, over }: Pick<DragOverEvent, 'active' | 'over'>) => {
    if (before && over) onOrder(arrayMove(before, before.indexOf(String(active.id)), before.indexOf(String(over.id))))
  }
  const said = (id: string | number, over?: { id: string | number } | null) =>
    t.order.moved(items.find((item) => item.id === id)?.label ?? '', listed.indexOf(String(over?.id ?? id)) + 1, listed.length)
  const announcements: Announcements = {
    onDragStart: ({ active }) => said(active.id),
    onDragOver: ({ active, over }) => said(active.id, over),
    onDragEnd: ({ active, over }) => said(active.id, over),
    onDragCancel: ({ active }) => said(active.id),
  }
  return (
    <Popover>
      <PopoverTrigger asChild>{button}</PopoverTrigger>
      <PopoverContent align="end" className="w-56 gap-0 p-1" onEscapeKeyDown={(event) => { if (before) event.preventDefault() }}>
        <DndContext
          sensors={sensors}
          collisionDetection={closestCenter}
          modifiers={[({ transform }) => ({ ...transform, x: 0 })]}
          accessibility={{ announcements, screenReaderInstructions: { draggable: t.order.help } }}
          onDragStart={() => setBefore(ids)}
          onDragOver={move}
          onDragEnd={() => { setBefore(null); onDone?.(ids) }}
          onDragCancel={() => { if (before) onOrder(before); setBefore(null) }}
        >
          <SortableContext items={listed} strategy={verticalListSortingStrategy}>
            {listed.map((id) => <Row key={id} {...items.find((one) => one.id === id)!} />)}
          </SortableContext>
        </DndContext>
        {children}
      </PopoverContent>
    </Popover>
  )
}

/** Dragged from anywhere on it with the mouse, and from its grip with the keys. */
function Row({ id, label, content, fixed }: OrderItem) {
  const { attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging } = useSortable({ id, disabled: fixed })
  return (
    <div
      ref={setNodeRef}
      {...listeners}
      style={{ transform: transform ? `translateY(${transform.y}px)` : undefined, transition }}
      className={cn('flex h-8 touch-none items-center gap-2 rounded-md pr-2 pl-1 select-none', !fixed && 'cursor-grab hover:bg-accent', isDragging && 'relative z-1 cursor-grabbing bg-accent shadow-md')}
    >
      {fixed ? <span className="w-5" /> : (
        <button ref={setActivatorNodeRef} type="button" {...attributes} aria-label={t.order.move(label)} className="flex h-6 w-5 cursor-[inherit] items-center justify-center rounded text-muted-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring">
          <GripVertical className="size-3.5" />
        </button>
      )}
      {content}
    </div>
  )
}
