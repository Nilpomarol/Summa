import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type KeyboardEvent, type MouseEvent, type ReactNode } from 'react'
import {
  columnOrderingFeature, columnResizingFeature, columnSizingFeature, columnVisibilityFeature, createColumnHelper, createSortedRowModel, functionalUpdate, metaHelper, rowSortingFeature,
  FlexRender, tableFeatures, useTable, type ColumnDef, type Row,
} from '@tanstack/react-table'
import { flushSync } from 'react-dom'
import { defaultRangeExtractor, useVirtualizer } from '@tanstack/react-virtual'
import { ArrowDown, ArrowUp, ChevronDown, Ellipsis, EyeOff, X, type LucideIcon } from 'lucide-react'
import { ColumnControl } from '@/components/column-control'
import { OptionPicker, type Option } from '@/components/option-picker'
import { useTablePrefs } from '@/components/data-table-prefs'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import {
  ContextMenu, ContextMenuContent, ContextMenuItem, ContextMenuSeparator, ContextMenuShortcut, ContextMenuSub, ContextMenuSubContent, ContextMenuSubTrigger, ContextMenuTrigger,
} from '@/components/ui/context-menu'
import { keep, keptAt } from '@/hooks/use-kept'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

type ColumnMeta = {
  /** Never cut, however little room there is. An amount never is. */
  whole?: boolean
  align?: 'end'
  /** Stays in sight at that side while the rest scrolls sideways. */
  pin?: 'start' | 'end'
  /** Takes the width the others leave, once they show all they say. */
  grow?: boolean
  /** Not shown until asked for. */
  optional?: boolean
  /** Told under its name. */
  note?: string
  // The rows of each table are of a type of their own.
  /** What a row says in it, where that is not its value: the longest are what its width is taken from. */
  // oxlint-disable-next-line no-explicit-any
  told?: (row: any) => string
  /** Colours the cell of a row, as a tile with a little room around it. */
  // oxlint-disable-next-line no-explicit-any
  fill?: (row: any) => string | undefined
}

const features = tableFeatures({
  columnOrderingFeature, columnVisibilityFeature, columnSizingFeature, columnResizingFeature, rowSortingFeature,
  sortedRowModel: createSortedRowModel(),
  columnMeta: metaHelper<ColumnMeta>(),
})

export const columnsFor = <T extends object>() => createColumnHelper<typeof features, T>()
// The columns of one table hold values of different types. Each is given its id, by which it is remembered.
// oxlint-disable-next-line no-explicit-any
export type Columns<T extends object> = ColumnDef<typeof features, T, any>[]

/** Something that can be done to the picked rows: the one source for the right-click menu (also behind each row's ⋯), the bar over several rows and the keys. */
export type RowAction<T> = {
  label: string
  icon: LucideIcon
  keys?: { label: string; key: string; ctrl?: boolean }
  destructive?: boolean
  /** A destructive one calls [gone] once the rows are, and the selection goes on to the next. */
  run?: (rows: T[], gone: () => void) => void
  /** Offered as a list to choose from, in place of [run]. */
  options?: Option[]
  choose?: (rows: T[], value: string) => void
}

type Selection = { ids: ReadonlySet<string>; anchor: string | null; cursor: string | null }
const nothing: Selection = { ids: new Set(), anchor: null, cursor: null }
const only = (id: string): Selection => ({ ids: new Set([id]), anchor: id, cursor: id })

const ROW = 34
const TALL = 54
const AIRY = 42
const NAMES = 32
const NOTED = 46
const CHECK = 36
const MENU = 36
const FOLD = 30
/** With more rows than these, only some of each column are measured: the [LONGEST], and the longest but for the [RARE] ones. */
const FEW = 60
const LONGEST = 8
const RARE = 0.2

/**
 * Every ledger and list in the app: columns as wide as what they say, that sort, move, resize and hide, sections that fold, rows
 * picked as in any Windows list, and what can be done to them. A page gives it columns and rows.
 */
export function DataTable<T extends object>({ id, data, columns, rowId, section, inside, foldedFirst, unfolded, actions, onOpen, pages, tall, sheet, totals, faded, toolbar, summary, pickedSummary, empty, defaultSort }: {
  /** Names the table where its columns are remembered. */
  id: string
  data: T[]
  columns: Columns<T>
  rowId: (row: T) => string
  /** Parts the rows under headings while they are sorted by [by]. */
  section?: { by: string; of: (row: T) => { key: string; label: string }; /** Told at the end of its heading, over the last column. */ aside?: (key: string) => ReactNode }
  /** The rows that go under one, which folds over them. */
  inside?: (row: T) => T[]
  /** They start folded, until one is left open. */
  foldedFirst?: boolean
  /** Shows them all for now, whatever is folded. */
  unfolded?: boolean
  actions: (rows: T[]) => RowAction<T>[]
  onOpen: (row: T) => void
  /** Each row is a page of its own: one click opens it, and there is nothing to pick. */
  pages?: boolean
  /** Rows of two lines. */
  tall?: boolean
  /** Figures to compare across as much as down: more room, no bands, and opened at its last columns. */
  sheet?: boolean
  /** Lines that stay at its foot, each with what it says under each column, by the column's id. */
  totals?: { key: string; strong?: boolean; cells: Record<string, ReactNode> }[]
  /** Over and done with: told more quietly. */
  faded?: (row: T) => boolean
  toolbar: ReactNode
  /** What the rows in sight come to, beside the toolbar. */
  summary?: ReactNode
  /** What the picked rows come to, in the bar over them. */
  pickedSummary?: (rows: T[]) => ReactNode
  empty: ReactNode
  /** With none, the rows keep the order they come in, and sorting can be taken off again. */
  defaultSort: { id: string; desc: boolean }[]
}) {
  const rowHeight = tall ? TALL : sheet ? AIRY : ROW
  const HEADER = columns.some(({ meta }) => meta?.note) ? NOTED : NAMES
  const prefs = useTablePrefs((state) => state.tables[id])
  const save = useTablePrefs((state) => state.save)
  const optional = useMemo(() => Object.fromEntries(columns.filter((column) => column.meta?.optional).map((column) => [column.id!, false])), [columns])
  const visibility = { ...optional, ...prefs?.visibility }
  const sizing = prefs?.sizing ?? {}
  const sorting = prefs?.sorting ?? defaultSort
  // A pinned column keeps its side; the others go as they were left, and one that is new after them.
  const order = useMemo(() => {
    const placed = (pin?: 'start' | 'end') => columns.filter((column) => column.meta?.pin === pin).map((column) => column.id!)
    const free = placed()
    const left = (prefs?.order ?? []).filter((column) => free.includes(column))
    return [...placed('start'), ...left, ...free.filter((column) => !left.includes(column)), ...placed('end')]
  }, [columns, prefs?.order])

  /** The column whose edge was last taken, at the width it had. */
  const [held, setHeld] = useState<{ id: string; width: number } | null>(null)
  const table = useTable({
    features, data, columns,
    getRowId: rowId,
    getSubRows: inside,
    defaultColumn: { minSize: 64, maxSize: 2000, sortUndefined: 'last', sortFn: compareValues },
    enableSortingRemoval: defaultSort.length === 0,
    columnResizeMode: 'onChange',
    state: { columnVisibility: visibility, columnSizing: { ...(held && { [held.id]: held.width }), ...sizing }, columnOrder: order, sorting },
    onColumnVisibilityChange: (next) => save(id, { visibility: functionalUpdate(next, visibility) }),
    onColumnSizingChange: (next) => {
      const sized = functionalUpdate(next, sizing)
      // Taking an edge and leaving it there is not giving it a width.
      if (!held || sized[held.id] !== held.width || held.id in sizing) save(id, { sizing: sized })
    },
    onSortingChange: (next) => save(id, { sorting: functionalUpdate(next, sorting) }),
  })

  const rows = table.getRowModel().rows
  const isFolded = useMemo(() => {
    const toggled = new Set(prefs?.toggled)
    return (key: string) => toggled.has(key) !== Boolean(foldedFirst)
  }, [prefs?.toggled, foldedFirst])
  /** Folds or unfolds those that are not so yet. */
  const fold = useCallback((keys: string[], on: boolean) => {
    const toggled = new Set(prefs?.toggled)
    for (const key of keys) if (on === Boolean(foldedFirst)) toggled.delete(key); else toggled.add(key)
    save(id, { toggled: [...toggled] })
  }, [id, save, prefs?.toggled, foldedFirst])
  const toggle = useCallback((key: string) => fold([key], !isFolded(key)), [fold, isFolded])
  const sectioned = section && sorting[0]?.id === section.by ? section : undefined
  const { items, shown } = useMemo(() => {
    type Heading = { kind: 'section'; key: string; label: string; count: number }
    const items: (Heading | { kind: 'row'; row: (typeof rows)[number] })[] = []
    let open: Heading | undefined
    for (const row of rows) {
      if (sectioned) {
        const { key, label } = sectioned.of(row.original)
        if (open?.key !== key) items.push((open = { kind: 'section', key, label, count: 0 }))
        open.count++
        if (isFolded(key)) continue
      }
      items.push({ kind: 'row', row })
      if (unfolded || !isFolded(row.id)) items.push(...row.subRows.map((row) => ({ kind: 'row' as const, row })))
    }
    return { items, shown: items.flatMap((item) => (item.kind === 'row' ? [item.row.id] : [])) }
  }, [rows, sectioned, isFolded, unfolded])

  const rowOf = (target: string | null | undefined) => items.flatMap((item) => (item.kind === 'row' && item.row.id === target ? [item.row] : []))[0]
  const heads = unfolded ? [] : rows.filter((row) => row.subRows.length > 0)
  const allFolded = heads.length > 0 && heads.every((row) => isFolded(row.id))

  // What was picked and is no longer shown does not count.
  const [selection, setSelection] = useState<Selection>(nothing)
  const picked = items.flatMap((item) => (item.kind === 'row' && selection.ids.has(item.row.id) ? [item.row.original] : []))
  const offered = picked.length > 0 ? actions(picked) : []
  const everything: Selection = { ids: new Set(shown), anchor: shown[0] ?? null, cursor: shown[0] ?? null }
  const allPicked = shown.length > 0 && picked.length === shown.length

  const scroller = useRef<HTMLDivElement>(null)
  // Coming back finds it where it was.
  useLayoutEffect(() => { scroller.current!.scrollTop = keptAt<number>(`scroll-${id}`) ?? 0 }, [id])
  useLayoutEffect(() => { if (sheet) scroller.current!.scrollLeft = scroller.current!.scrollWidth }, [sheet])
  const headings = useMemo(() => items.flatMap((item, index) => (item.kind === 'section' ? [index] : [])), [items])
  const currentHeading = useRef(-1)
  const virtual = useVirtualizer({
    count: items.length,
    getScrollElement: () => scroller.current,
    estimateSize: (index) => (items[index].kind === 'row' ? rowHeight : ROW),
    getItemKey: (index) => { const item = items[index]; return item.kind === 'row' ? item.row.id : `section-${item.key}` },
    overscan: 6,
    scrollPaddingStart: HEADER + ROW,
    // The heading of the rows in view stays over them.
    rangeExtractor: (range) => {
      currentHeading.current = headings.findLast((index) => index <= range.startIndex) ?? -1
      const inView = defaultRangeExtractor(range)
      return currentHeading.current < 0 || inView.includes(currentHeading.current) ? inView : [currentHeading.current, ...inView]
    },
  })

  function pick(target: string, { ctrl = false, shift = false } = {}) {
    setSelection((was) => {
      if (pages) return only(target)
      if (shift && was.anchor !== null && shown.includes(was.anchor)) {
        const [from, to] = [shown.indexOf(was.anchor), shown.indexOf(target)].sort((a, b) => a - b)
        return { ids: new Set(shown.slice(from, to + 1)), anchor: was.anchor, cursor: target }
      }
      if (!ctrl) return only(target)
      const ids = new Set(was.ids)
      if (!ids.delete(target)) ids.add(target)
      return { ids, anchor: target, cursor: target }
    })
  }

  function moveTo(index: number, shift: boolean) {
    const target = shown[Math.max(0, Math.min(shown.length - 1, index))]
    if (target === undefined) return
    pick(target, { shift })
    virtual.scrollToIndex(items.findIndex((item) => item.kind === 'row' && item.row.id === target))
  }

  function run(action: RowAction<T>) {
    action.run?.(picked, () => {
      const last = shown.findLastIndex((row) => selection.ids.has(row))
      const stays = (row: string) => !selection.ids.has(row)
      const next = shown.slice(last + 1).find(stays) ?? shown.slice(0, last).findLast(stays)
      setSelection(next ? only(next) : nothing)
    })
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.target !== event.currentTarget || event.altKey) return
    const at = selection.cursor === null ? -1 : shown.indexOf(selection.cursor)
    const page = Math.floor(((scroller.current?.clientHeight ?? 0) - HEADER) / rowHeight) - 1
    const steps: Record<string, number> = { ArrowDown: at + 1, ArrowUp: at - 1, PageDown: at + page, PageUp: at - page, Home: 0, End: shown.length - 1 }
    const action = offered.find(({ run, keys }) => run && keys && keys.key === event.key && Boolean(keys.ctrl) === event.ctrlKey)
    const row = inside && !unfolded ? rowOf(selection.cursor) : undefined
    // As in any tree: the arrows open and close a row, and from one inside, go back to what it is in.
    if (row && event.key === 'ArrowRight') { if (isFolded(row.id)) toggle(row.id) }
    else if (row && event.key === 'ArrowLeft') {
      if (row.parentId) moveTo(shown.indexOf(row.parentId), false)
      else if (row.subRows.length > 0 && !isFolded(row.id)) toggle(row.id)
    } else if (event.key in steps) moveTo(steps[event.key], event.shiftKey)
    else if (event.ctrlKey && event.key === 'a' && !pages) setSelection(everything)
    else if (event.key === 'Escape') setSelection(nothing)
    else if (action) run(action)
    else return
    event.preventDefault()
  }

  const rowAt = (event: MouseEvent) => (event.target as HTMLElement).closest<HTMLElement>('[data-row]')?.dataset.row

  const check = inside ? FOLD : pages ? 6 : CHECK
  const visible = table.getVisibleLeafColumns()
  type Column = (typeof visible)[number]
  const ends = visible.filter((column) => column.columnDef.meta?.pin === 'end')

  // Columns take the width of what they say. It is measured on a copy out of sight, drawn only for that, and
  // the most rows there have been decide, so that searching and filtering move nothing.
  // Sheets, and trees with their bars, keep the widths they are given.
  const given = sheet || Boolean(inside)
  const shape = visible.map((column) => column.id).join()
  const [fit, setFit] = useState<{ of?: ReadonlySet<T>; shape?: string; most: number; widths: Record<string, { usual: number; all: number }> }>({ most: 0, widths: {} })
  const copy = useRef<HTMLDivElement>(null)
  // Fewer of the rows already measured can say nothing longer.
  const known = useMemo(() => fit.of !== undefined && data.every((row) => fit.of!.has(row)), [fit.of, data])
  const measuring = !given && (!known || fit.shape !== shape)
  useLayoutEffect(() => {
    if (!measuring) return
    const widths = { ...fit.widths }
    for (const column of copy.current!.children) {
      const { id = '', size } = (column as HTMLElement).dataset
      const [usual, all] = [...column.children].map((some) => Math.ceil(some.getBoundingClientRect().width))
      const was = data.length < fit.most ? widths[id] : undefined
      widths[id] = { usual: was?.usual ?? Math.min(usual, Number(size ?? Infinity)), all: Math.max(was?.all ?? 0, all) }
    }
    setFit({ of: new Set(data), shape, widths, most: Math.max(fit.most, data.length) })
  }, [measuring, fit, data, shape])
  // Another font is of another width.
  useEffect(() => {
    const again = () => setFit({ most: 0, widths: {} })
    document.fonts.addEventListener('loadingdone', again)
    return () => document.fonts.removeEventListener('loadingdone', again)
  }, [])
  /** The rows whose text is the longest in a column, without the rare ones and with them. */
  const longest = (column: Column) => {
    if (rows.length <= FEW) return [rows, rows]
    const told = rows.map((row) => ({ row, text: column.columnDef.meta?.told?.(row.original) ?? String(row.getValue(column.id) ?? '') })).sort((a, b) => b.text.length - a.text.length)
    return [Math.floor(rows.length * RARE), 0].map((from) => {
      const some = new Map<string, (typeof rows)[number]>()
      for (let at = from; at < told.length && some.size < LONGEST; at++) if (!some.has(told[at].text)) some.set(told[at].text, told[at].row)
      return [...some.values()]
    })
  }

  /** From the least a column can be to all it says: with little room, what is rarely as long gives way first, so that one long note does not cut every account. */
  const span = (column: Column) => {
    const { id, columnDef: { size = 0, meta } } = column
    const own = sizing[id] ?? (given ? size : undefined)
    if (own !== undefined) return { least: own, all: own }
    const { usual, all } = fit.widths[id] ?? { usual: size, all: size }
    return { least: meta?.align === 'end' || meta?.whole ? all : meta?.grow ? Math.max(usual, Math.min(all, size)) : usual, all }
  }
  // What is left over goes to the one that grows, unless it was given a width, and then to the last that moves.
  const spare = given ? undefined : visible.find((column) => column.columnDef.meta?.grow && !(column.id in sizing)) ?? visible.findLast((column) => column.columnDef.meta?.pin !== 'end')
  const tracks = {
    gridTemplateColumns: [
      `${check}px`,
      ...visible.map((column) => {
        const { least, all } = span(column)
        if (given && column.columnDef.meta?.grow) return `minmax(${least}px, 1fr)`
        return `minmax(${least}px, ${all}px)${column === spare ? ' minmax(0, 1fr)' : ''}`
      }),
      `${MENU}px`,
    ].join(' '),
  }
  const cellStyle = (column: Column) => {
    const { pin } = column.columnDef.meta ?? {}
    return {
      ...(column === spare && { gridColumn: 'span 2' }),
      ...(pin && { position: 'sticky' as const, zIndex: 1 }),
      ...(pin === 'start' && { left: check - 1 }),
      ...(pin === 'end' && { right: ends.slice(ends.indexOf(column) + 1).reduce((room, after) => room + span(after).all, MENU) - 1 }),
    }
  }
  const width = visible.reduce((sum, column) => sum + span(column).least, check + MENU)
  // The same object while it says the same: a row already drawn is not drawn again as others come into view or are picked.
  const told = JSON.stringify({ check, tracks, cells: Object.fromEntries(visible.map((column) => [column.id, cellStyle(column)])) })
  const look = useMemo<Look>(() => ({ ...JSON.parse(told), columns }), [told, columns])

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="@container flex min-h-12 flex-wrap items-center gap-x-4 gap-y-1 border-b px-4 py-1.5">
        <div className="min-w-0 flex-1 has-data-[slot=month-nav]:min-w-fit">{toolbar}</div>
        {summary}
        <ColumnControl
          columns={order.map((column) => table.getColumn(column)!).filter((column) => column.getCanHide()).map((column) => ({ id: column.id, label: column.columnDef.header as string, visible: column.getIsVisible() }))}
          onToggle={(column, on) => table.getColumn(column)?.toggleVisibility(on)}
          onOrder={(next) => save(id, { order: next })}
          onReset={() => save(id, { visibility: undefined, sizing: undefined, order: undefined, sorting: undefined })}
        />
      </div>

      <div className="@container relative min-h-0 flex-1">
        {measuring && (
          <div aria-hidden inert className="invisible absolute size-0 overflow-hidden">
            <div ref={copy}>
              {visible.map((column) => (
                <div key={column.id} data-id={column.id} data-size={rows.length <= FEW ? column.columnDef.size : undefined}>
                  {longest(column).map((some, at) => (
                    <div key={at} className="w-max">
                      {/* With room for its arrow. */}
                      <div className="pr-6.5 pl-2.5 text-xs font-medium whitespace-nowrap">{column.columnDef.header as string}</div>
                      {some.map((row) => {
                        const cell = row.getVisibleCells().find((cell) => cell.column.id === column.id)
                        return cell && <div key={row.id} className={cn(cellClass(column.columnDef.meta), 'whitespace-nowrap')}><table.FlexRender cell={cell} /></div>
                      })}
                    </div>
                  ))}
                </div>
              ))}
            </div>
          </div>
        )}
        {rows.length === 0 && <div className="absolute inset-0 top-8 z-10 flex">{empty}</div>}
        <div
          ref={scroller}
          role={inside ? 'treegrid' : 'grid'}
          aria-multiselectable={!pages}
          aria-rowcount={shown.length}
          aria-activedescendant={selection.cursor ? `${id}-${selection.cursor}` : undefined}
          tabIndex={0}
          autoFocus
          onKeyDown={onKeyDown}
          onScroll={({ currentTarget }) => keep(`scroll-${id}`, currentTarget.scrollTop)}
          className="h-full overflow-auto outline-none"
        >
          <div role="row" className={cn('sticky top-0 z-20 grid border-b text-xs text-muted-foreground', sheet ? 'bg-background' : 'bg-muted')} style={{ height: HEADER, minWidth: width, ...tracks }}>
            <div className="sticky left-0 z-2 flex shrink-0 items-center justify-center bg-inherit" style={{ width: check }}>
              {!pages && (
                <Checkbox
                  aria-label={t.table.selectAll}
                  checked={allPicked || (picked.length > 0 && 'indeterminate')}
                  onCheckedChange={() => setSelection(allPicked ? nothing : everything)}
                />
              )}
              {heads.length > 0 && <FoldButton open={!allFolded} label={allFolded ? t.table.unfoldAll : t.table.foldAll} onClick={() => fold(heads.map((row) => row.id), !allFolded)} />}
            </div>
            {table.getHeaderGroups()[0].headers.map((header) => {
              const { column } = header
              const meta = column.columnDef.meta
              const sorted = column.getIsSorted()
              return (
                <ContextMenu key={header.id}>
                  <ContextMenuTrigger asChild>
                    <div
                      role="columnheader"
                      aria-sort={sorted ? (sorted === 'asc' ? 'ascending' : 'descending') : undefined}
                      className={cn(cellClass(meta), !meta?.pin && 'relative')}
                      style={cellStyle(column)}
                    >
                      <button type="button" tabIndex={-1} onClick={() => column.toggleSorting()} className={cn('flex min-w-0 items-center gap-1 hover:text-foreground', sorted && 'font-medium text-foreground')}>
                        <span className={cn('min-w-0 truncate', meta?.note && 'text-right leading-tight')} title={meta?.note && `${column.columnDef.header} · ${meta.note}`}>
                          {meta?.note ? <><span className="block truncate font-medium text-foreground">{column.columnDef.header as string}</span><span className="block truncate font-normal">{meta.note}</span></> : column.columnDef.header as string}
                        </span>
                        {sorted && (sorted === 'asc' ? <ArrowUp className="size-3 shrink-0" /> : <ArrowDown className="size-3 shrink-0" />)}
                      </button>
                      {meta?.pin !== 'end' && (
                        <div
                          onPointerDown={({ currentTarget }) => { const wide = currentTarget.parentElement!.offsetWidth; flushSync(() => setHeld({ id: column.id, width: Math.min(wide, given ? wide : span(column).all) })) }}
                          onMouseDown={header.getResizeHandler()}
                          onTouchStart={header.getResizeHandler()}
                          onDoubleClick={() => column.resetSize()}
                          className={cn('absolute inset-y-0 right-0 w-1.5 cursor-col-resize hover:bg-ring/60', column.getIsResizing() && 'bg-ring')}
                        />
                      )}
                    </div>
                  </ContextMenuTrigger>
                  <ContextMenuContent>
                    <ContextMenuItem onSelect={() => column.toggleSorting(false)}><ArrowUp />{t.table.ascending}</ContextMenuItem>
                    <ContextMenuItem onSelect={() => column.toggleSorting(true)}><ArrowDown />{t.table.descending}</ContextMenuItem>
                    {column.getCanHide() && (
                      <>
                        <ContextMenuSeparator />
                        <ContextMenuItem onSelect={() => column.toggleVisibility(false)}><EyeOff />{t.table.hide}</ContextMenuItem>
                      </>
                    )}
                  </ContextMenuContent>
                </ContextMenu>
              )
            })}
            <div className="sticky right-0 z-1 shrink-0 bg-inherit" style={{ width: MENU }} />
          </div>

          <ContextMenu>
            <ContextMenuTrigger
              asChild
              onContextMenu={(event) => {
                const row = rowAt(event)
                if (!row) event.preventDefault()
                else if (!selection.ids.has(row)) pick(row)
              }}
            >
              <div
                className="relative bg-background"
                style={{ height: virtual.getTotalSize(), minWidth: width }}
                onClick={(event) => {
                  const row = rowAt(event)
                  if (row && pages) return onOpen(rowOf(row).original)
                  if (row) pick(row, { ctrl: event.ctrlKey || (event.target as HTMLElement).closest('[data-check]') !== null, shift: event.shiftKey })
                  scroller.current?.focus({ preventScroll: true })
                }}
                onDoubleClick={(event) => {
                  const row = rowOf(rowAt(event))
                  if (row && !pages && !event.ctrlKey && !event.shiftKey) onOpen(row.original)
                }}
              >
                {virtual.getVirtualItems().map(({ index, key, start }) => {
                  const item = items[index]
                  const place = index === currentHeading.current
                    ? { position: 'sticky' as const, top: HEADER, zIndex: 10, height: ROW }
                    : { position: 'absolute' as const, top: start, left: 0, right: 0, height: item.kind === 'row' ? rowHeight : ROW }
                  if (item.kind === 'section') {
                    const open = !isFolded(item.key)
                    return (
                      <div key={key} className="flex items-center justify-between border-b border-border/70 bg-background text-xs" style={place}>
                        <button
                          type="button"
                          tabIndex={-1}
                          aria-expanded={open}
                          onClick={() => toggle(item.key)}
                          className="sticky left-0 flex h-full items-center gap-2 px-3 font-medium"
                        >
                          <ChevronDown className={cn('size-3.5 text-muted-foreground transition-transform', !open && '-rotate-90')} />
                          {item.label}
                          <span className="font-normal text-muted-foreground tabular-nums">{item.count}</span>
                        </button>
                        {section?.aside && <div className="sticky right-0 flex gap-4 pl-4 tabular-nums" style={{ paddingRight: MENU + 10 }}>{section.aside(item.key)}</div>}
                      </div>
                    )
                  }
                  const { row } = item
                  return (
                    <Line
                      key={key} id={`${id}-${row.id}`} row={row} start={start} height={rowHeight} look={look} tree={Boolean(inside)} pages={pages} faded={faded}
                      selected={selection.ids.has(row.id)} open={row.subRows.length > 0 ? unfolded || !isFolded(row.id) : undefined} onToggle={unfolded ? undefined : toggle}
                    />
                  )
                })}
              </div>
            </ContextMenuTrigger>
            <ContextMenuContent className="min-w-56" onCloseAutoFocus={(event) => { event.preventDefault(); scroller.current?.focus({ preventScroll: true }) }}>
              {offered.map((action, index) => (
                <div key={action.label}>
                  {action.destructive && index > 0 && <ContextMenuSeparator />}
                  {action.options ? (
                    <ContextMenuSub>
                      <ContextMenuSubTrigger><action.icon />{action.label}</ContextMenuSubTrigger>
                      <ContextMenuSubContent className="max-h-80 overflow-y-auto">
                        {action.options.map((option) => (
                          <ContextMenuItem key={option.value} disabled={option.heading} className={option.within && 'pl-7'} onSelect={() => action.choose?.(picked, option.value)}>{option.mark}{option.label}</ContextMenuItem>
                        ))}
                      </ContextMenuSubContent>
                    </ContextMenuSub>
                  ) : (
                    <ContextMenuItem variant={action.destructive ? 'destructive' : 'default'} onSelect={() => run(action)}>
                      <action.icon />{action.label}
                      {action.keys && <ContextMenuShortcut>{action.keys.label}</ContextMenuShortcut>}
                    </ContextMenuItem>
                  )}
                </div>
              ))}
            </ContextMenuContent>
          </ContextMenu>
          {totals && rows.length > 0 && (
            <div role="rowgroup" className="sticky bottom-0 z-20 border-y bg-background py-1" style={{ minWidth: width }}>
              {totals.map(({ key, strong, cells }) => (
                <div key={key} role="row" className={cn('grid bg-background', strong ? 'font-semibold' : 'text-muted-foreground')} style={{ height: ROW, ...tracks }}>
                  <div className="sticky left-0 z-2 shrink-0 bg-inherit" style={{ width: check }} />
                  {visible.map((column) => <div key={column.id} role="gridcell" className={cellClass(column.columnDef.meta)} style={cellStyle(column)}>{cells[column.id]}</div>)}
                  <div className="sticky right-0 z-1 shrink-0 bg-inherit" style={{ width: MENU }} />
                </div>
              ))}
            </div>
          )}
        </div>

        {picked.length > 1 && (
          <div className="absolute bottom-5 left-1/2 z-30 flex -translate-x-1/2 items-center gap-1 rounded-lg border bg-popover p-1 pl-3 shadow-lg">
            <span className="mr-2 flex gap-3 whitespace-nowrap tabular-nums">{t.table.selected(picked.length)}{pickedSummary?.(picked)}</span>
            {offered.map((action) => action.options ? (
              <OptionPicker key={action.label} options={action.options} selected={[]} onSelect={(value) => action.choose?.(picked, value)} side="top">
                <Button variant="ghost" size="sm" title={action.label} aria-label={action.label}><action.icon /><span className="@max-3xl:hidden">{action.label}</span></Button>
              </OptionPicker>
            ) : (
              <Button key={action.label} variant={action.destructive ? 'destructive' : 'ghost'} size="sm" onClick={() => run(action)}><action.icon />{action.label}</Button>
            ))}
            <Button variant="ghost" size="icon-sm" aria-label={t.table.deselect} onClick={() => setSelection(nothing)}><X /></Button>
          </div>
        )}
      </div>
    </div>
  )
}

const cellClass = (meta?: ColumnMeta) =>
  cn('flex items-center overflow-hidden bg-inherit px-2.5', meta?.align === 'end' && 'justify-end tabular-nums')

/** How the rows are laid out: the columns, and the place of each cell by its column's id. */
type Look = { check: number; tracks: CSSProperties; cells: Record<string, CSSProperties>; columns: unknown }

type LineProps<T extends object> = {
  id: string; row: Row<typeof features, T>; start: number; height: number; look: Look; tree: boolean; pages?: boolean; faded?: (row: T) => boolean
  selected: boolean; open?: boolean; onToggle?: (id: string) => void
}
/** A row, drawn again only when something of its own changes. */
const Line = memo(function Line<T extends object>({ id, row, start, height, look, tree, pages, faded, selected, open, onToggle }: LineProps<T>) {
  return (
    <div
      id={id}
      data-row={row.id}
      role="row"
      aria-selected={selected}
      aria-level={tree ? row.depth + 1 : undefined}
      aria-expanded={open}
      className={cn('group/row grid', pages && 'cursor-pointer', 'after:pointer-events-none after:absolute after:inset-x-0 after:bottom-0 after:z-3 after:h-px after:bg-border/70', selected ? 'bg-row-selected' : 'bg-background hover:bg-row-hover')}
      style={{ position: 'absolute', top: start, left: 0, right: 0, height, ...look.tracks }}
    >
      <div data-check className="sticky left-0 z-2 flex shrink-0 items-center justify-center bg-inherit" style={{ width: look.check }}>
        {/* The row answers the click; the box only shows it. */}
        {!pages && <Checkbox checked={selected} tabIndex={-1} aria-label={t.table.selectRow} className={cn('pointer-events-none', !selected && 'opacity-0 group-hover/row:opacity-100')} />}
        {open !== undefined && onToggle && <FoldButton open={open} label={open ? t.table.fold : t.table.unfold} onClick={() => onToggle(row.id)} />}
      </div>
      {row.getVisibleCells().map((cell) => (
        <div key={cell.id} role="gridcell" className={cn(cellClass(cell.column.columnDef.meta), faded?.(row.original) && '[&>*]:opacity-80', row.depth > 0 && cell.column.columnDef.meta?.pin === 'start' && 'pl-[34px]', cell.column.columnDef.meta?.fill && 'rounded-[10px] border-2 border-transparent bg-clip-padding px-2')} style={{ ...look.cells[cell.column.id], backgroundColor: cell.column.columnDef.meta?.fill?.(row.original) }}>
          <FlexRender cell={cell} />
        </div>
      ))}
      <div className="sticky right-0 z-1 flex shrink-0 items-center justify-center bg-inherit" style={{ width: MENU }}><RowMenuButton /></div>
    </div>
  )
}) as <T extends object>(props: LineProps<T>) => ReactNode

/** Opens and closes what is under a row, or under all of them; the row itself does not take the click. */
const FoldButton = ({ open, label, onClick }: { open: boolean; label: string; onClick: () => void }) => (
  <Button variant="ghost" size="icon-xs" tabIndex={-1} aria-label={label} title={label} className="text-muted-foreground" onClick={(event) => { event.stopPropagation(); onClick() }}>
    <ChevronDown className={cn('transition-transform', !open && '-rotate-90')} />
  </Button>
)

/** Says that the row has a menu, and opens that same menu under itself. */
function RowMenuButton() {
  return (
    <Button
      variant="ghost"
      size="icon-xs"
      tabIndex={-1}
      aria-label={t.table.rowMenu}
      title={t.table.rowMenu}
      className="text-muted-foreground"
      onClick={(event) => {
        event.stopPropagation()
        const { left, bottom } = event.currentTarget.getBoundingClientRect()
        event.currentTarget.dispatchEvent(new window.MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: left, clientY: bottom + 4 }))
      }}
      onDoubleClick={(event) => event.stopPropagation()}
    >
      <Ellipsis />
    </Button>
  )
}

/** Amounts as numbers, the rest as a Catalan reader would order them. */
function compareValues(a: { getValue: (id: string) => unknown }, b: { getValue: (id: string) => unknown }, id: string) {
  const [x, y] = [a.getValue(id), b.getValue(id)]
  return typeof x === 'number' && typeof y === 'number' ? x - y : String(x).localeCompare(String(y), 'ca')
}
