import type { ButtonHTMLAttributes } from 'react'
import { BUTTON_BASE, BUTTON_VARIANTS } from './buttonStyles'

type Variant = keyof typeof BUTTON_VARIANTS

export function Button({ variant = 'primary', className = '', ...props }: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant }) {
  return <button type="button" className={`${BUTTON_BASE} ${BUTTON_VARIANTS[variant]} ${className}`} {...props} />
}
