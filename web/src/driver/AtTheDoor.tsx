import { useState } from 'react'
import type { DriverStop, StopResult } from '../api/types'
import { Button } from '../ui/Button'
import { ConfirmButton } from '../ui/ConfirmButton'
import { ErrorBox } from '../ui/ErrorBox'
import { FailedForm } from './FailedForm'
import { SignaturePad } from './SignaturePad'
import { canTryAgain, useSaveProof } from './driverApi'
import { makeSmaller } from './picture'

interface Props {
  stop: DriverStop
  busy: boolean
  onFinish: (result: StopResult) => void
}

/**
 * The steps at the door: first a photo or a signature, then "delivered". A broken camera or a slow network must not
 * stop the driver, so it also works without a picture.
 */
export function AtTheDoor({ stop, busy, onFinish }: Props) {
  const [view, setView] = useState<'start' | 'signature' | 'failed'>('start')
  const [isReplacing, setIsReplacing] = useState(false)
  const saving = useSaveProof(stop.orderId)
  const hasProof = stop.hasProof && !isReplacing
  const question = `Does ${stop.recipientName} have the package? You cannot change this later.`

  function save(makePicture: () => Promise<Blob>) {
    setView('start')
    saving.mutate(makePicture, { onSuccess: () => setIsReplacing(false) })
  }

  if (view === 'failed') {
    return <FailedForm busy={busy} onSave={onFinish} onCancel={() => setView('start')} />
  }
  if (view === 'signature') {
    return (
      <SignaturePad
        recipientName={stop.recipientName}
        busy={saving.isPending}
        onSave={(signature) => save(async () => signature)}
        onCancel={() => setView('start')}
      />
    )
  }
  return (
    <div className="space-y-3 [&>button]:w-full">
      {saving.isError && (
        <ErrorBox>
          <p className="text-base font-semibold">The picture is not saved.</p>
          <p>{saving.error.message}</p>
          {canTryAgain(saving.error) && (
            <Button type="button" className="mt-3 w-full" onClick={() => save(saving.variables)}>
              Try again
            </Button>
          )}
        </ErrorBox>
      )}
      {hasProof ? (
        <>
          <p role="status" className="flex items-center justify-between rounded-md bg-brand/10 pl-4 text-brand">
            The picture is saved.
            <button type="button" className="px-4 underline" onClick={() => setIsReplacing(true)}>
              Replace
            </button>
          </p>
          <ConfirmButton
            label="Delivered"
            question={question}
            busy={busy}
            onConfirm={() => onFinish({ result: 'DELIVERED' })}
          />
        </>
      ) : (
        <>
          <PhotoButton busy={saving.isPending} onPhoto={(photo) => save(() => makeSmaller(photo))} />
          <button
            type="button"
            disabled={saving.isPending}
            className="rounded-md border-2 border-brand font-medium text-brand disabled:opacity-60"
            onClick={() => setView('signature')}
          >
            Signature
          </button>
        </>
      )}
      <button
        type="button"
        disabled={busy}
        className="rounded-md border-2 border-danger font-medium text-danger disabled:opacity-60"
        onClick={() => setView('failed')}
      >
        Not delivered
      </button>
      {!hasProof && (
        <ConfirmButton
          isLink
          label="Deliver without a picture"
          question={question}
          busy={busy}
          onConfirm={() => onFinish({ result: 'DELIVERED' })}
        />
      )}
    </div>
  )
}

/** "capture" opens the camera at once. On a computer, it opens the list of files. */
function PhotoButton({ busy, onPhoto }: { busy: boolean; onPhoto: (photo: Blob) => void }) {
  return (
    <label
      className={`flex min-h-14 cursor-pointer items-center justify-center rounded-md bg-brand font-medium text-white
        focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-brand ${busy ? 'opacity-60' : ''}`}
    >
      {busy ? 'Saving the picture …' : 'Take a photo'}
      <input
        type="file"
        accept="image/*"
        capture="environment"
        disabled={busy}
        className="sr-only"
        onChange={(event) => {
          const photo = event.target.files?.[0]
          // Without this, the same photo could not be chosen a second time.
          event.target.value = ''
          if (photo) {
            onPhoto(photo)
          }
        }}
      />
    </label>
  )
}
