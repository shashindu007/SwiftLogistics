import { useState } from 'react'
import type { DriverStop, StopResult } from '../api/types'
import { ConfirmButton } from '../ui/ConfirmButton'
import { showKilograms } from '../ui/units'
import { FailedForm } from './FailedForm'

interface Props {
  stop: DriverStop
  number: number
  /** False when the driver has chosen another stop from the list. */
  isNext: boolean
  busy: boolean
  onFinish: (result: StopResult) => void
}

/** The stop that the driver works on, with everything that is needed at the door. */
export function StopCard({ stop, number, isNext, busy, onFinish }: Props) {
  const [isFailing, setIsFailing] = useState(false)

  return (
    <section aria-label={isNext ? 'Next stop' : 'Chosen stop'} className="rounded-lg border-2 border-brand bg-white p-5">
      <p className="flex items-center justify-between font-medium text-brand">
        <span>
          {isNext ? 'Next stop' : 'Chosen stop'}, number {number}
        </span>
        {stop.priority === 'HIGH' && <strong className="rounded bg-danger px-2 py-0.5 text-sm text-white">Urgent</strong>}
      </p>
      <p className="mt-2 text-2xl font-semibold break-words">{stop.address}</p>
      <p className="mt-1 text-lg break-words">{stop.recipientName}</p>
      <p className="mt-1 text-muted">
        {stop.quantity} × {stop.product}, {showKilograms(stop.weightGrams)}, {stop.orderNumber}
      </p>
      {stop.note && (
        <p className="mt-3 border-l-4 border-signal bg-signal/15 px-3 py-2 break-words whitespace-pre-line">{stop.note}</p>
      )}
      <a
        href={`https://www.google.com/maps/dir/?api=1&destination=${stop.latitude},${stop.longitude}`}
        target="_blank"
        rel="noreferrer"
        className="mt-4 flex min-h-14 items-center justify-center rounded-md border-2 border-brand font-medium text-brand"
      >
        Open the map
      </a>

      {stop.status === 'OUT_FOR_DELIVERY' ? (
        <div className="mt-3 space-y-3 [&>button]:w-full">
          {isFailing ? (
            <FailedForm busy={busy} onSave={onFinish} onCancel={() => setIsFailing(false)} />
          ) : (
            <>
              <ConfirmButton
                label="Delivered"
                question={`Does ${stop.recipientName} have the package? You cannot change this later.`}
                busy={busy}
                onConfirm={() => onFinish({ result: 'DELIVERED' })}
              />
              <button
                type="button"
                disabled={busy}
                className="rounded-md border-2 border-danger font-medium text-danger disabled:opacity-60"
                onClick={() => setIsFailing(true)}
              >
                Not delivered
              </button>
            </>
          )}
        </div>
      ) : (
        <p className="mt-4 rounded-md bg-signal/15 px-4 py-3">This package is not on the vehicle yet.</p>
      )}
    </section>
  )
}
