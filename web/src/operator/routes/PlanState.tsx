import { type ReactNode, useEffect, useState } from 'react'
import { ErrorBox } from '../../ui/ErrorBox'
import { useRoutePlan } from './routeApi'

const USUAL_TIME = 10_000

/** What happens with the last plan. The ROS works in the background, so the answer comes later. */
export function PlanState({ id }: { id: string }) {
  const plan = useRoutePlan(id)
  const [isLate, setIsLate] = useState(false)

  useEffect(() => {
    const timer = window.setTimeout(() => setIsLate(true), USUAL_TIME)
    return () => window.clearTimeout(timer)
  }, [])

  if (plan.data?.status === 'FAILED') {
    return (
      <div className="mb-6">
        <ErrorBox>Nothing was changed. {plan.data.problem}.</ErrorBox>
      </div>
    )
  }
  if (plan.data?.status === 'PLANNED') {
    const { notPlanned } = plan.data
    return (
      <Message>
        Done. The routes are up to date.
        {notPlanned > 0 && ` ${notPlanned} of the orders fit in no vehicle. They wait for the next plan.`}
      </Message>
    )
  }
  return (
    <Message>
      {isLate
        ? 'The ROS does not answer. We try again by ourselves, and you can leave this page.'
        : 'The ROS is planning …'}
    </Message>
  )
}

function Message({ children }: { children: ReactNode }) {
  return (
    <p role="status" className="mb-6 rounded-md border border-brand/40 bg-brand/5 px-4 py-3 text-sm text-brand">
      {children}
    </p>
  )
}
