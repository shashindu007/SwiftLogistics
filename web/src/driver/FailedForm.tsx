import type { FormEvent } from 'react'
import type { DeliveryFailure, StopResult } from '../api/types'
import { DELIVERY_FAILURE } from '../orders/status'
import { Button } from '../ui/Button'
import { TextArea } from '../ui/TextField'

interface Props {
  busy: boolean
  onSave: (result: StopResult) => void
  onCancel: () => void
}

/** Why the package could not be delivered. */
export function FailedForm({ busy, onSave, onCancel }: Props) {
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    onSave({
      result: 'FAILED',
      reason: form.get('reason') as DeliveryFailure,
      note: String(form.get('note')).trim() || undefined,
    })
  }

  return (
    <form onSubmit={submit} className="space-y-4">
      <fieldset>
        <legend className="font-semibold">Why not?</legend>
        <div className="mt-2 divide-y divide-line rounded-md border border-line">
          {Object.entries(DELIVERY_FAILURE).map(([reason, text]) => (
            <label key={reason} className="flex min-h-12 items-center gap-3 px-3">
              <input type="radio" name="reason" value={reason} required className="size-5 accent-brand" />
              {text}
            </label>
          ))}
        </div>
      </fieldset>
      <TextArea label="Note for the office" name="note" maxLength={500} rows={2} />
      <Button busy={busy} className="w-full">
        Save as not delivered
      </Button>
      <button type="button" className="w-full underline" onClick={onCancel}>
        Back
      </button>
    </form>
  )
}
