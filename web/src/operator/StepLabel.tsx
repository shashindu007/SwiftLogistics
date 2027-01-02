import type { Step } from '../api/types'
import { STEP_STATUS } from './stepStatus'

export function StepLabel({ status }: { status: Step['status'] }) {
  return (
    <span className={`inline-block rounded border px-2 py-0.5 text-xs font-medium ${STEP_STATUS[status].color}`}>
      {STEP_STATUS[status].label}
    </span>
  )
}
