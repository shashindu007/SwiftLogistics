import { useMutation } from '@tanstack/react-query'
import { type FormEvent, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { ApiError } from '../api/client'
import type { NewOrder } from '../api/types'
import { Button } from '../ui/Button'
import { ErrorBox } from '../ui/ErrorBox'
import { TextArea, TextField } from '../ui/TextField'
import { PositionMap } from './PositionMap'
import { submitOrder } from './orderApi'

export function NewOrderPage() {
  const navigate = useNavigate()
  // The key belongs to this form, and not to the click. After an error, the same form sends the same key again.
  // So there is only one order, even if the first request was saved and only its answer was lost.
  const [idempotencyKey] = useState(() => crypto.randomUUID())
  const [latitude, setLatitude] = useState('')
  const [longitude, setLongitude] = useState('')
  const submitting = useMutation({
    mutationFn: (order: NewOrder) => submitOrder(idempotencyKey, order),
    onSuccess: (order) => navigate(`/orders/${order.id}`),
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    submitting.mutate(toOrder(new FormData(event.currentTarget)))
  }

  function pick(newLatitude: number, newLongitude: number) {
    // 5 digits are about 1 meter.
    setLatitude(newLatitude.toFixed(5))
    setLongitude(newLongitude.toFixed(5))
  }

  const fields = submitting.error instanceof ApiError ? submitting.error.fields : {}
  const hasPosition = latitude !== '' && longitude !== ''
  return (
    <form onSubmit={submit} className="max-w-2xl space-y-8">
      <h1 className="text-2xl font-semibold">New order</h1>

      <fieldset className="space-y-4">
        <legend className="mb-3 font-semibold">Package</legend>
        <TextField label="Product" name="product" maxLength={200} required error={fields.product} />
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField label="Quantity" name="quantity" type="number" min={1} max={1000} defaultValue={1} required
            error={fields.quantity} />
          <TextField label="Weight of the package (kg)" name="weight" type="number" min={0.001} max={1000} step={0.001}
            required error={fields.weightGrams} />
        </div>
      </fieldset>

      <fieldset className="space-y-4">
        <legend className="mb-3 font-semibold">Delivery</legend>
        <TextField label="Recipient" name="recipientName" maxLength={100} required error={fields.recipientName} />
        <TextArea label="Address" name="address" maxLength={300} required error={fields.address} />
        <p className="text-sm text-muted">Click on the map, or type the position.</p>
        <PositionMap position={hasPosition ? [Number(latitude), Number(longitude)] : null} onPick={pick} />
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField label="Latitude" name="latitude" type="number" min={-90} max={90} step="any" required
            value={latitude} onChange={(event) => setLatitude(event.target.value)} error={fields.latitude} />
          <TextField label="Longitude" name="longitude" type="number" min={-180} max={180} step="any" required
            value={longitude} onChange={(event) => setLongitude(event.target.value)} error={fields.longitude} />
        </div>
      </fieldset>

      <fieldset className="space-y-4">
        <legend className="mb-3 font-semibold">More</legend>
        <label className="flex min-h-11 items-center gap-3">
          <input type="checkbox" name="urgent" className="size-5 accent-brand" />
          This order is urgent
        </label>
        <TextArea label="Note for the driver (optional)" name="note" maxLength={500} error={fields.note} />
      </fieldset>

      {submitting.isError && <SubmitProblem error={submitting.error} />}
      <Button busy={submitting.isPending}>{submitting.isError ? 'Try again' : 'Send order'}</Button>
    </form>
  )
}

function SubmitProblem({ error }: { error: Error }) {
  const status = error instanceof ApiError ? error.status : 0
  if (status === 422) {
    return (
      <ErrorBox>
        Your first version of this order was already accepted, and then you changed the form. Look at{' '}
        <Link to="/orders" className="font-medium underline">
          your orders
        </Link>{' '}
        before you send another one.
      </ErrorBox>
    )
  }
  if (status === 0 || status >= 500) {
    return (
      <ErrorBox>
        {error.message} Perhaps your order is saved, and perhaps not. Click “Try again”. You will never get the same
        order twice.
      </ErrorBox>
    )
  }
  return <ErrorBox>{error.message}</ErrorBox>
}

function toOrder(form: FormData): NewOrder {
  const note = String(form.get('note')).trim()
  return {
    product: String(form.get('product')),
    quantity: Number(form.get('quantity')),
    // The client types kilograms, and the platform works with whole grams.
    weightGrams: Math.round(Number(form.get('weight')) * 1000),
    recipientName: String(form.get('recipientName')),
    address: String(form.get('address')),
    latitude: Number(form.get('latitude')),
    longitude: Number(form.get('longitude')),
    priority: form.has('urgent') ? 'HIGH' : 'NORMAL',
    note: note === '' ? undefined : note,
  }
}
