import { useMutation } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import type { Route, WaitingOrder } from '../../api/types'
import { Button } from '../../ui/Button'
import { ErrorBox } from '../../ui/ErrorBox'
import { SelectField } from '../../ui/TextField'
import { showKilograms } from '../../ui/units'
import { addUrgentOrder } from './routeApi'

interface Props {
  orders: WaitingOrder[]
  routes: Route[]
  onPlan: (planId: string) => void
}

export function UrgentOrder({ orders, routes, onPlan }: Props) {
  // A route can change only when the ROS is not planning it, and when there is still work.
  const possible = routes.filter((route) => !route.planningSince && route.stops.some((stop) => !stop.finishedAt))
  const adding = useMutation({
    mutationFn: (form: FormData) => addUrgentOrder(String(form.get('route')), String(form.get('order'))),
    onSuccess: (plan) => onPlan(plan.id),
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    adding.mutate(new FormData(event.currentTarget))
  }

  if (orders.length === 0 || possible.length === 0) {
    return <p className="text-sm">{orders.length === 0 ? 'No order is waiting.' : 'No route of this day can take an order.'}</p>
  }
  return (
    <form onSubmit={submit} className="space-y-4">
      <SelectField label="Order" name="order">
        {orders.map((order) => (
          <option key={order.orderId} value={order.orderId}>
            {order.orderNumber}
            {order.priority === 'HIGH' && ' (urgent)'}, {showKilograms(order.weightGrams)}, {order.address}
          </option>
        ))}
      </SelectField>
      <SelectField label="Route" name="route">
        {possible.map((route) => (
          <option key={route.id} value={route.id}>
            {route.driverName}, {route.stops.length} stops
          </option>
        ))}
      </SelectField>
      {adding.isError && <ErrorBox>{adding.error.message}</ErrorBox>}
      <Button busy={adding.isPending}>Add to this route</Button>
    </form>
  )
}
