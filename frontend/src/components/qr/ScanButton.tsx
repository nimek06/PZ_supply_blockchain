import { lazy, Suspense, useState } from 'react'
import { Button } from '../ui/Button'

// Skaner (z biblioteką wasm) ładuje się dopiero po kliknięciu, żeby nie spowalniać startu strony.
const BatchQrScanner = lazy(() => import('./BatchQrScanner'))

export function ScanButton({ onBatch, variant = 'secondary' }: { onBatch: (batchNumber: string) => void; variant?: 'secondary' | 'inverse' }) {
  const [open, setOpen] = useState(false)
  if (!open) {
    return (
      <div>
        <Button variant={variant} onClick={() => setOpen(true)}>
          Skanuj kod QR
        </Button>
      </div>
    )
  }
  return (
    <div className="w-full bg-panel p-3 text-ink">
      <Suspense fallback={<p className="text-sm text-muted">Uruchamiam skaner…</p>}>
        <BatchQrScanner
          onBatch={(batchNumber) => {
            setOpen(false)
            onBatch(batchNumber)
          }}
          onClose={() => setOpen(false)}
        />
      </Suspense>
    </div>
  )
}
