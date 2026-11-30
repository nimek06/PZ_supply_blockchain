import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './app/App'
import './app/fonts'
import './app/styles.css'

const root = document.getElementById('root')
if (!root) throw new Error('brak elementu #root w index.html')

createRoot(root).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
