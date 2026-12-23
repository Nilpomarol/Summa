import { StrictMode } from 'react'
import { isTauri } from '@tauri-apps/api/core'
import { QueryClientProvider } from '@tanstack/react-query'
import { createRoot } from 'react-dom/client'
import { queryClient } from '@/data/api'
import { followSize } from '@/lib/size'
import './index.css'
import App from './App.tsx'

// The app has its own right-click menus; the browser's (back, reload…) is only of use in a text field.
if (isTauri()) addEventListener('contextmenu', (event) => { if (!(event.target as Element).closest('input, textarea')) event.preventDefault() })

followSize()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}><App /></QueryClientProvider>
  </StrictMode>,
)
