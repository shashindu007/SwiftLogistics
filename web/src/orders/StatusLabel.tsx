import type { OrderStatus } from '../api/types'
import { STATUS } from './status'

export function StatusLabel({ status }: { status: OrderStatus }) {
  return (
    <span className={`inline-block rounded border px-2 py-0.5 text-xs font-medium ${STATUS[status].color}`}>
      {STATUS[status].label}
    </span>
  )
}
