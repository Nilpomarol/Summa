import { useEffect, useRef, useState, useSyncExternalStore, type PointerEvent, type ReactNode } from 'react'
import { invoke, isTauri } from '@tauri-apps/api/core'
import { listen } from '@tauri-apps/api/event'
import { getCurrentWindow } from '@tauri-apps/api/window'
import { ArrowLeft } from '@/components/fluent-icons'
import { Button } from '@/components/ui/button'
import { noDialog } from '@/hooks/use-undoing'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** What moves the window. It answers with a form or a question open, and leaves them as they are. */
export const STRIP = {
  'data-tauri-drag-region': true,
  onPointerDown: (event: PointerEvent) => { if (!noDialog()) event.stopPropagation() },
}

/** The top of the window, in the place of Windows' own, with the window's buttons. The rest of it moves the window. */
export function TitleBar({ children }: { children?: ReactNode }) {
  return (
    <header {...STRIP} className="pointer-events-auto flex h-10 w-full shrink-0 items-center text-sidebar-foreground">
      {children}
      {isTauri() && <WindowButtons />}
    </header>
  )
}

/** Summa's ribbon and its name, which go to the start once there [is one](home). */
export function Brand({ home }: { home?: boolean }) {
  return (
    <button type="button" disabled={!home} onClick={() => go('home')} className="flex h-8 items-center gap-2.5 rounded-md px-2 outline-none focus-visible:ring-2 focus-visible:ring-sidebar-ring">
      <img src="/logo.svg" alt="" draggable={false} className="h-6 w-4 shrink-0" />
      <span className="font-brand text-[21px] leading-none font-medium tracking-tight text-[#fbf4e8] group-data-[collapsible=icon]:hidden">{t.app}</span>
    </button>
  )
}

const onMove = (moved: () => void) => {
  window.navigation?.addEventListener('currententrychange', moved)
  return () => window.navigation?.removeEventListener('currententrychange', moved)
}

/** To the page one was on, as Alt+← does. */
export function Back() {
  const can = useSyncExternalStore(onMove, () => window.navigation?.canGoBack ?? true)
  return (
    <Button variant="ghost" size="icon-sm" disabled={!can} aria-label={t.nav.back} title={`${t.nav.back} · Alt+←`} onClick={() => history.back()} className={cn(BAR_BUTTON, '[view-transition-name:back]')}>
      <ArrowLeft />
    </Button>
  )
}

/** A button on the window's dark edge. */
export const BAR_BUTTON = 'hover:bg-sidebar-accent hover:text-sidebar-accent-foreground dark:hover:bg-sidebar-accent [&_svg]:size-5!'

const w = t.window

/** Minimise, maximise and close, drawn as Windows does, with the figures of its own font. */
function WindowButtons() {
  const [maximised, setMaximised] = useState(false)
  // Windows' menu of places needs a window of its own over the button (`snap.rs`), which has the pointer in its stead.
  const [over, setOver] = useState(false)
  const maximise = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    const place = () => {
      const { x, y, width, height } = maximise.current!.getBoundingClientRect()
      const [left, top, right, bottom] = [x, y, x + width, y + height].map((at) => Math.round(at * devicePixelRatio))
      void invoke('snap_area', { x: left, y: top, width: right - left, height: bottom - top })
      void getCurrentWindow().isMaximized().then(setMaximised)
    }
    place()
    addEventListener('resize', place)
    const heard = listen<boolean>('over-maximise', ({ payload }) => setOver(payload))
    return () => { removeEventListener('resize', place); void heard.then((stop) => stop()) }
  }, [])
  const button = 'grid h-10 w-11.5 place-items-center text-[10px] text-sidebar-accent-foreground outline-none [font-family:"Segoe_Fluent_Icons","Segoe_MDL2_Assets"] hover:bg-white/10 active:bg-white/6'
  return (
    <div className="ml-auto flex">
      <button type="button" tabIndex={-1} aria-label={w.minimise} title={w.minimise} className={button} onClick={() => void getCurrentWindow().minimize()}>{'\uE921'}</button>
      <button ref={maximise} type="button" tabIndex={-1} aria-label={maximised ? w.restore : w.maximise} className={cn(button, over && 'bg-white/10')} onClick={() => void getCurrentWindow().toggleMaximize()}>{maximised ? '\uE923' : '\uE922'}</button>
      <button type="button" tabIndex={-1} aria-label={w.close} title={w.close} className={cn(button, 'hover:bg-[#c42b1c] hover:text-white active:bg-[#c42b1c]/90')} onClick={() => void getCurrentWindow().close()}>{'\uE8BB'}</button>
    </div>
  )
}
