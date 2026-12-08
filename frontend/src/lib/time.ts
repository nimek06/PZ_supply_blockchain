import { useEffect, useState } from 'react'

// Czas z API i łańcucha to sekundy Unix (UnixSeconds), nie milisekundy.

export function nowSeconds(): number {
  return Math.floor(Date.now() / 1000)
}

export function formatUnix(seconds: number): string {
  return new Date(seconds * 1000).toLocaleString('pl-PL', { dateStyle: 'short', timeStyle: 'medium' })
}

const relative = new Intl.RelativeTimeFormat('pl', { numeric: 'auto' })

const UNITS: [Intl.RelativeTimeFormatUnit, number][] = [
  ['day', 86_400],
  ['hour', 3_600],
  ['minute', 60],
  ['second', 1],
]

/** "za 3 minuty", "2 godziny temu". */
export function formatRelative(seconds: number, now: number): string {
  const diff = seconds - now
  const [unit, size] = UNITS.find(([, size]) => Math.abs(diff) >= size) ?? UNITS[UNITS.length - 1]!
  return relative.format(Math.trunc(diff / size), unit)
}

/** Bieżący czas w sekundach, odświeżany co `intervalMs`, np. do odliczania terminu podpisu. */
export function useNowSeconds(intervalMs = 1_000): number {
  const [now, setNow] = useState(nowSeconds)
  useEffect(() => {
    const timer = setInterval(() => setNow(nowSeconds()), intervalMs)
    return () => clearInterval(timer)
  }, [intervalMs])
  return now
}
