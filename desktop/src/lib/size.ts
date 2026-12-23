import { isTauri } from '@tauri-apps/api/core'
import { LogicalSize } from '@tauri-apps/api/dpi'
import { getCurrentWebview } from '@tauri-apps/api/webview'
import { getCurrentWindow } from '@tauri-apps/api/window'
import { create } from 'zustand'
import { persist } from 'zustand/middleware'

export const SIZES = ['1', '1.1', '1.25'] as const

/** How large everything is drawn, over what Windows already enlarges. */
export const useSize = create<{ size: (typeof SIZES)[number] }>()(persist((): { size: (typeof SIZES)[number] } => ({ size: '1' }), { name: 'summa-size' }))

/** The window as it is in `tauri.conf.json`, never so small that the menu no longer fits. */
const [WIDTH, HEIGHT] = [900, 560]

/** Draws the app at the size chosen, from now on. */
export function followSize() {
  if (!isTauri()) return
  const draw = ({ size }: { size: string }) => {
    void getCurrentWebview().setZoom(Number(size))
    void getCurrentWindow().setMinSize(new LogicalSize(WIDTH * Number(size), HEIGHT * Number(size)))
  }
  draw(useSize.getState())
  useSize.subscribe(draw)
}
