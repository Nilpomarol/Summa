import { Component, type ErrorInfo, type ReactNode } from 'react'
import { EmptyState } from '@/components/page'
import { Button } from '@/components/ui/button'
import { t } from '@/strings'

/** Keeps a page that cannot be drawn from taking the menu with it: it says so in its place, until one goes to another [place] or tries again. */
export class PageGuard extends Component<{ place: string; children: ReactNode }, { error: unknown }> {
  state = { error: null as unknown }
  static getDerivedStateFromError = (error: unknown) => ({ error: error ?? 'unknown' })
  componentDidCatch(error: unknown, { componentStack }: ErrorInfo) { console.error(error, componentStack) }
  componentDidUpdate(before: { place: string }) { if (this.state.error !== null && before.place !== this.props.place) this.setState({ error: null }) }

  render() {
    const { error } = this.state
    if (error === null) return this.props.children
    return (
      <EmptyState title={t.broken.title} body={t.broken.body}>
        <Button onClick={() => this.setState({ error: null })}>{t.broken.again}</Button>
        {/* Not for the owner to read, but what whoever looks into it will ask for. */}
        <p className="max-w-xl text-xs break-words text-muted-foreground select-text">{String(error)}</p>
      </EmptyState>
    )
  }
}
