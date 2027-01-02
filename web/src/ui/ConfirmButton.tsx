import { useState } from 'react'
import { Button } from './Button'

interface Props {
  label: string
  /** What happens after a yes. */
  question: string
  busy: boolean
  onConfirm: () => void
}

/** Asks before it does something, so nobody does it with a wrong click. */
export function ConfirmButton({ label, question, busy, onConfirm }: Props) {
  const [asking, setAsking] = useState(false)

  if (!asking) {
    return (
      <Button type="button" busy={busy} onClick={() => setAsking(true)}>
        {label}
      </Button>
    )
  }
  return (
    <div role="group" aria-label={label} className="flex flex-wrap items-center gap-3">
      <p className="text-sm">{question}</p>
      <Button
        type="button"
        autoFocus
        onClick={() => {
          setAsking(false)
          onConfirm()
        }}
      >
        Yes, {label.toLowerCase()}
      </Button>
      <button type="button" className="min-h-11 px-2 text-sm underline" onClick={() => setAsking(false)}>
        No
      </button>
    </div>
  )
}
