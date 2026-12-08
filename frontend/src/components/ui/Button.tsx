import type { ButtonHTMLAttributes } from 'react'
import { buttonClass } from './buttonStyles'

type Props = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: 'primary' | 'secondary' | 'inverse' | 'ghost'
  size?: 'md' | 'sm'
}

export function Button({ variant = 'primary', size = 'md', className = '', ...props }: Props) {
  return <button type="button" className={`${buttonClass(variant, size)} ${className}`} {...props} />
}
