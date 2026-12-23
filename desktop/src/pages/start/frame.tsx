import type { ReactNode } from 'react'
import { Brand, TitleBar } from '@/components/title-bar'

/** The app's window while it has no pages to show: the same dark edge around the same sheet, with [side] in the place of the menu. */
export const Frame = ({ side, children }: { side?: ReactNode; children: ReactNode }) => (
  <div className="flex h-full flex-col bg-sidebar">
    <TitleBar>{!side && <div className="pl-4"><Brand /></div>}</TitleBar>
    <div className="flex min-h-0 flex-1 p-2 pt-0">
    {side && <aside className="relative isolate flex w-2/5 max-w-md shrink-0 flex-col overflow-hidden p-8 text-sidebar-foreground max-md:hidden">{side}</aside>}
    <main className="@container grid min-w-0 flex-1 overflow-y-auto rounded-xl bg-background p-6 shadow-sm ring-1 ring-border">{children}</main>
    </div>
  </div>
)
