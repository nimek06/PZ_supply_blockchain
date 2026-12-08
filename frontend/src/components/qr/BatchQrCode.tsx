import { QRCodeSVG } from 'qrcode.react'
import { LABEL } from '../ui/label'
import { passportUrl } from './parseBatchQr'

// Etykieta partii: QR z publicznym adresem paszportu. Bez podpisów, kluczy i tokenów.
export function BatchQrCode({ batchNumber, appOrigin }: { batchNumber: string; appOrigin: string }) {
  const url = passportUrl(batchNumber, appOrigin)
  return (
    <figure className="flex w-44 flex-col gap-2 border-2 border-ink p-3">
      <figcaption className={LABEL}>Kod na etykietę</figcaption>
      <QRCodeSVG value={url} size={148} marginSize={0} title={`Kod QR paszportu ${batchNumber}`} />
      <span className="font-mono text-[10px] leading-tight break-all text-muted">{url}</span>
    </figure>
  )
}
