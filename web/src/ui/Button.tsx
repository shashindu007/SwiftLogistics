import type { ButtonHTMLAttributes } from 'react'

interface Props extends ButtonHTMLAttributes<HTMLButtonElement> {
  /** The request is running. The button is locked until the answer comes. */
  busy?: boolean
}

export function Button({ busy = false, disabled, className = '', children, ...rest }: Props) {
  return (
    <button
      {...rest}
      disabled={disabled || busy}
      aria-busy={busy}
      className={`min-h-11 rounded-md bg-brand px-5 font-medium text-white hover:bg-brand-dark disabled:cursor-not-allowed disabled:opacity-60 ${className}`}
    >
      {busy ? 'Please wait …' : children}
    </button>
  )
}
