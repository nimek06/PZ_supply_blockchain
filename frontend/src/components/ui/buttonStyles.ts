type Variant = 'primary' | 'secondary' | 'inverse' | 'ghost'
type Size = 'md' | 'sm'

export const BUTTON_BASE =
  'inline-flex items-center justify-center font-bold whitespace-nowrap transition-colors focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-signal disabled:cursor-not-allowed'

export const BUTTON_SIZES: Record<Size, string> = {
  md: 'h-12 px-6 text-[15px]',
  sm: 'h-10 px-4 text-sm',
}

export const BUTTON_VARIANTS: Record<Variant, string> = {
  primary: 'bg-signal text-ink hover:bg-signal-strong disabled:bg-line disabled:text-muted',
  secondary: 'border-2 border-ink text-ink hover:bg-ink hover:text-panel disabled:border-line disabled:text-muted disabled:hover:bg-transparent',
  inverse: 'border-2 border-panel text-panel hover:bg-panel hover:text-ink disabled:opacity-50',
  ghost: 'text-sm text-ink underline decoration-signal decoration-[3px] underline-offset-[5px] hover:decoration-ink disabled:text-muted disabled:no-underline',
}

export function buttonClass(variant: Variant = 'primary', size: Size = 'md'): string {
  return `${BUTTON_BASE} ${variant === 'ghost' ? '' : BUTTON_SIZES[size]} ${BUTTON_VARIANTS[variant]}`
}
