import type { ReactNode } from 'react'

const row = 'flex w-full items-center gap-2 rounded-md p-1 text-left'

/** One of the lists beside a page's chart: [note] heads its figures. */
export const AsideList = ({ title, note, children }: { title: string; note?: string; children: ReactNode }) => (
  <div>
    <h3 className="flex justify-between px-1 pb-1 text-xs text-muted-foreground"><span>{title}</span><span>{note}</span></h3>
    <ul className="tabular-nums">{children}</ul>
  </div>
)

/** A line of it, which opens its own page when it has one. */
export const AsideRow = ({ onOpen, children }: { onOpen?: () => void; children: ReactNode }) => (
  <li>
    {onOpen
      ? <button type="button" onClick={onOpen} className={`${row} outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset`}>{children}</button>
      : <div className={row}>{children}</div>}
  </li>
)
