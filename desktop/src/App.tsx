import { useState, type ComponentType } from 'react'
import { ThemeProvider, useTheme } from 'next-themes'
import { useHotkeys } from 'react-hotkeys-hook'
import {
  Sidebar, SidebarContent, SidebarFooter, SidebarGroup, SidebarGroupLabel, SidebarHeader, SidebarInset, SidebarMenu, SidebarMenuButton, SidebarMenuItem, SidebarProvider,
  SidebarTrigger,
} from '@/components/ui/sidebar'
import { Kbd } from '@/components/ui/kbd'
import { Toaster } from '@/components/ui/sonner'
import { TooltipProvider } from '@/components/ui/tooltip'
import { ChoiceDialog } from '@/components/choice-dialog'
import { Airplane, ArrowSync, Bars, Desktop, Home, List, Moon, People, Pie, Savings, Search as SearchIcon, Settings, Shapes, Sun, Wallet } from '@/components/fluent-icons'
import { PageGuard } from '@/components/page-guard'
import { Back, BAR_BUTTON, Brand, STRIP, TitleBar } from '@/components/title-bar'
import { restartService, useArrivals, useStart } from '@/data/api'
import { noDialog, useUndoing } from '@/hooks/use-undoing'
import { go, usePlace } from '@/lib/place'
import { cn } from '@/lib/utils'
import { AccountsPage } from '@/pages/accounts/page'
import { AnalysisPage } from '@/pages/analysis/page'
import { BudgetsPage } from '@/pages/budgets/page'
import { CategoriesPage } from '@/pages/categories/page'
import { MovementsPage } from '@/pages/movements/page'
import { GoalsPage } from '@/pages/goals/page'
import { HomePage } from '@/pages/home/page'
import { PeoplePage } from '@/pages/people/page'
import { DueReminder } from '@/pages/recurring/due-reminder'
import { RecurringPage } from '@/pages/recurring/page'
import { Search } from '@/pages/search'
import { SettingsPage } from '@/pages/settings/page'
import { Stopped, Unopened } from '@/pages/start/trouble'
import { Welcome } from '@/pages/start/welcome'
import { TagsPage } from '@/pages/tags/page'
import { TripsPage } from '@/pages/trips/page'
import { t } from '@/strings'

type Page = { id: string; label: string; icon: ComponentType }

/** The pages in the app's own order, under its own groups. */
const groups: { label?: string; pages: Page[] }[] = [
  { pages: [{ id: 'home', label: t.nav.home, icon: Home }, { id: 'movements', label: t.nav.movements, icon: List }, { id: 'analysis', label: t.nav.analysis, icon: Bars }] },
  { label: t.nav.money, pages: [{ id: 'accounts', label: t.nav.accounts, icon: Wallet }, { id: 'goals', label: t.nav.goals, icon: Savings }, { id: 'people', label: t.nav.people, icon: People }] },
  { label: t.nav.planning, pages: [{ id: 'budgets', label: t.nav.budgets, icon: Pie }, { id: 'recurring', label: t.nav.recurring, icon: ArrowSync }] },
  { label: t.nav.organization, pages: [{ id: 'categories', label: t.nav.categories, icon: Shapes }, { id: 'trips', label: t.nav.trips, icon: Airplane }] },
]
const settings: Page = { id: 'settings', label: t.nav.settings, icon: Settings }
/** The pages that Ctrl and a digit open, the tenth with 0. */
const numbered = groups.flatMap(({ pages }) => pages).slice(0, 10)
const keysOf = ({ id }: Page) => {
  const at = numbered.findIndex((page) => page.id === id)
  return at >= 0 ? `Ctrl ${(at + 1) % 10}` : id === 'settings' ? 'Ctrl ,' : null
}

const searched = [...groups.flatMap(({ pages }) => pages), settings].map((page) => ({ ...page, keys: keysOf(page) }))

export default function App() {
  return (
    <ThemeProvider attribute="class" defaultTheme="system" disableTransitionOnChange scriptProps={{ type: "application/json" }}>
      <TooltipProvider delayDuration={400}>
        <Start />
        <Toaster offset={{ bottom: 76 }} position="bottom-right" />
      </TooltipProvider>
    </ThemeProvider>
  )
}

/** The pages or, when there is no data for them, what to do about it. They are there from the start, as nearly always there is. */
function Start() {
  const { data: start, isError, error, dataUpdatedAt } = useStart()
  // Told once each time it stops, so that what was being typed can be copied first.
  const [told, setTold] = useState(0)
  if (isError && !start) return <Stopped error={error} />
  if (start?.state === 'FIRST') return <Welcome />
  if (start && start.state !== 'READY') return <Unopened start={start} />
  return (
    <>
      <Pages />
      {isError && told !== dataUpdatedAt && (
        <ChoiceDialog title={t.start.lost} body={t.start.lostBody} choices={[{ label: t.start.restart, run: () => void restartService().then(() => setTold(0)) }]} onClose={() => setTold(dataUpdatedAt)} />
      )}
    </>
  )
}

function Pages() {
  const place = usePlace()
  const page = [...groups.flatMap(({ pages }) => pages), settings].find(({ id }) => id === (place.page === 'tags' ? 'trips' : place.page)) ?? groups[0].pages[0]
  const { undo } = useUndoing()
  useArrivals()
  useHotkeys('ctrl+z', undo, { preventDefault: true, enabled: noDialog })
  const opening = { preventDefault: true, enableOnFormTags: true, enabled: noDialog }
  useHotkeys(numbered.map((_, index) => `ctrl+${(index + 1) % 10}`), ({ key }) => go(numbered[(Number(key) + 9) % 10].id), opening)
  /** Null until it is first asked for: only then does it read what there is. */
  const [searching, setSearching] = useState<boolean | null>(null)
  useHotkeys('ctrl+k', () => setSearching(true), opening)
  useHotkeys('ctrl+comma', () => go('settings'), opening)
  return (
    <>
        <SidebarProvider defaultOpen={!document.cookie.includes('sidebar_state=false')} className="h-full min-h-0" style={{ '--sidebar-width': '13rem' } as React.CSSProperties}>
          <Navigation page={page} onSearch={() => setSearching(true)} />
          <div className="flex min-w-0 flex-1 flex-col">
            <TitleBar><Back /></TitleBar>
            <SidebarInset className="mr-2 mb-2 min-h-0 w-auto overflow-hidden rounded-xl shadow-sm ring-1 ring-border">
              <PageGuard place={`${place.page}/${place.item ?? ''}`}>{page.id === 'movements' ? <MovementsPage key={place.item} asked={place.item} /> : page.id === 'accounts' ? <AccountsPage id={place.item} /> : page.id === 'categories' ? <CategoriesPage id={place.item} /> : place.page === 'tags' ? <TagsPage id={place.item} /> : page.id === 'trips' ? <TripsPage id={place.item} /> : page.id === 'people' ? <PeoplePage id={place.item} /> : page.id === 'goals' ? <GoalsPage id={place.item} /> : page.id === 'recurring' ? <RecurringPage id={place.item} /> : page.id === 'analysis' ? <AnalysisPage /> : page.id === 'budgets' ? <BudgetsPage /> : page.id === 'settings' ? <SettingsPage /> : <HomePage />}</PageGuard>
            </SidebarInset>
          </div>
        </SidebarProvider>
        <DueReminder />
        {searching !== null && <Search open={searching} pages={searched} onClose={() => setSearching(false)} />}
    </>
  )
}

const themes = [
  { id: 'system', label: t.nav.system, icon: Desktop },
  { id: 'light', label: t.nav.light, icon: Sun },
  { id: 'dark', label: t.nav.dark, icon: Moon },
]

/** Its icon is where it is, whether the menu is folded or not. */
const ENTRY = 'gap-2.5 pl-1.5 text-[13px] transition-colors group-data-[collapsible=icon]:pl-1.5! hover:bg-sidebar-accent/50 data-active:bg-transparent data-active:[anchor-name:--here] data-active:[&_svg]:text-sidebar-primary [&_svg]:size-5'

function Navigation({ page, onSearch }: { page: Page; onSearch: () => void }) {
  const { theme = 'system', setTheme } = useTheme()
  const entry = (item: Page) => {
    const keys = keysOf(item)
    return (
      <SidebarMenuItem key={item.id} className="min-w-0 flex-1">
        <SidebarMenuButton
          isActive={item.id === page.id} onClick={() => go(item.id)} aria-current={item.id === page.id ? 'page' : undefined}
          tooltip={{ children: <>{item.label}{keys && <Kbd>{keys}</Kbd>}</> }}
          className={ENTRY}
        >
          <item.icon /><span className="truncate">{item.label}</span>
          {keys && item !== settings && <span aria-hidden className="ml-auto shrink-0 text-xs font-normal opacity-0 transition-opacity group-hover/menu-button:opacity-70 group-focus-visible/menu-button:opacity-70 group-data-[collapsible=icon]:hidden">{keys}</span>}
        </SidebarMenuButton>
      </SidebarMenuItem>
    )
  }
  const now = themes.find(({ id }) => id === theme) ?? themes[0]
  const next = themes[(themes.indexOf(now) + 1) % themes.length]
  return (
    // An open menu takes the pointer from the rest of the page, but not from here: a click closes it and goes where it says.
    <Sidebar variant="inset" collapsible="icon" className="pointer-events-auto pt-0">
      <SidebarHeader className="pt-0 pb-4">
        <div {...STRIP} className="relative flex h-10 items-center justify-between">
          <Brand home />
          {/* Folded, it lies unseen on the logo: a touch there unfolds the menu, as the pointer does by being on it. */}
          <SidebarTrigger aria-label={t.nav.collapse} title={`${t.nav.collapse} · Ctrl+B`} className={cn(BAR_BUTTON, 'group-data-[collapsible=icon]:absolute group-data-[collapsible=icon]:inset-x-0 group-data-[collapsible=icon]:w-8 group-data-[collapsible=icon]:bg-sidebar-accent group-data-[collapsible=icon]:not-focus-visible:opacity-0')} />
        </div>
        <SidebarMenu>
          <SidebarMenuItem>
            <SidebarMenuButton onClick={() => { if (noDialog()) onSearch() }} title={`${t.search.title} · Ctrl+K`} className={cn(ENTRY, 'bg-white/8 hover:bg-white/12 [&_svg]:mx-0.5 [&_svg]:size-4')}>
              <SearchIcon /><span className="truncate">{t.search.title}</span>
            </SidebarMenuButton>
          </SidebarMenuItem>
        </SidebarMenu>
      </SidebarHeader>
      {/* The mark slides to the page one is on, placed by its own entry, as in `Segmented`. */}
      <div className="relative isolate flex min-h-0 flex-1 flex-col [anchor-scope:--here]">
        <SidebarContent className="gap-1 group-data-[collapsible=icon]:overflow-auto">
          {groups.map(({ label, pages }) => (
            <SidebarGroup key={label ?? 'main'} className="py-1">
              {label && <SidebarGroupLabel className="h-7 group-data-[collapsible=icon]:mt-0">{label}</SidebarGroupLabel>}
              <SidebarMenu className="gap-0.5">{pages.map(entry)}</SidebarMenu>
            </SidebarGroup>
          ))}
        </SidebarContent>
        <SidebarFooter>
          <SidebarMenu className="gap-0.5">
            <SidebarMenuItem>
              <SidebarMenuButton onClick={() => setTheme(next.id)} title={t.nav.themeNext(next.label)} className={ENTRY}>
                <now.icon /><span className="truncate">{now.label}</span>
              </SidebarMenuButton>
            </SidebarMenuItem>
            {entry(settings)}
          </SidebarMenu>
        </SidebarFooter>
        <span aria-hidden className="absolute top-[anchor(top)] left-[anchor(left)] -z-1 h-[anchor-size(height)] w-[anchor-size(width)] rounded-md bg-sidebar-accent transition-[top] duration-250 ease-out [position-anchor:--here] motion-reduce:transition-none" />
      </div>
    </Sidebar>
  )
}
