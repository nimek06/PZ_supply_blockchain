type Variant = 'primary' | 'secondary' | 'ghost'

export const BUTTON_BASE =
  'inline-flex h-10 items-center justify-center rounded-md px-4 text-[15px] font-medium whitespace-nowrap transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ink disabled:cursor-not-allowed'

export const BUTTON_VARIANTS: Record<Variant, string> = {
  primary: 'bg-signal text-ink hover:bg-[#e3b31f] disabled:bg-line disabled:text-muted',
  secondary: 'border border-ink/25 bg-panel text-ink hover:border-ink disabled:border-line disabled:text-muted',
  ghost: 'px-2 text-muted underline-offset-4 hover:text-ink hover:underline disabled:text-muted/50 disabled:no-underline',
}
