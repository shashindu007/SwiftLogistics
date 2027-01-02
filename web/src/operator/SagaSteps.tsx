import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { LegacySystem, Saga, Step } from '../api/types'
import { ConfirmButton } from '../ui/ConfirmButton'
import { ErrorBox } from '../ui/ErrorBox'
import { showSeconds } from '../ui/time'
import { StepLabel } from './StepLabel'
import { restartSaga, useSaga } from './operatorApi'

const SYSTEMS: Record<LegacySystem, string> = { CMS: 'Contracts', WMS: 'Warehouse', ROS: 'Routes' }

/** Where the order is in each of the three systems, and the button to help it. */
export function SagaSteps({ orderId }: { orderId: string }) {
  const saga = useSaga(orderId)

  return (
    <section aria-labelledby="steps" className="mt-6">
      <h2 id="steps" className="mb-4 font-semibold">
        The three systems
      </h2>
      {saga.isError && <ErrorBox>{saga.error.message}</ErrorBox>}
      {saga.data && (
        <>
          <ol className="grid gap-4 md:grid-cols-3">
            {(Object.keys(SYSTEMS) as LegacySystem[]).map((system) => (
              <StepCard key={system} system={system} step={saga.data.steps.find((step) => step.step === system)} />
            ))}
          </ol>
          <Restart saga={saga.data} />
        </>
      )}
    </section>
  )
}

function StepCard({ system, step }: { system: LegacySystem; step: Step | undefined }) {
  return (
    <li className="rounded-lg border border-line bg-white p-4">
      <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
        <span>
          <span className="font-semibold">{system}</span> <span className="text-sm text-muted">{SYSTEMS[system]}</span>
        </span>
        {step && <StepLabel status={step.status} />}
      </div>
      {!step && <p className="text-sm text-muted">Nothing reported yet</p>}
      {step && (
        <div className="space-y-1 text-sm">
          {step.reference && <p className="font-mono">{step.reference}</p>}
          <p className="text-muted">{step.attempts === 1 ? '1 attempt' : `At least ${step.attempts} attempts`}</p>
          {step.problemSince && <p className="text-muted">Problem since {showSeconds(step.problemSince)}</p>}
          {step.error && <p className="break-words text-danger">{step.error}</p>}
        </div>
      )}
    </li>
  )
}

function Restart({ saga }: { saga: Saga }) {
  const client = useQueryClient()
  const restarting = useMutation({
    mutationFn: () => restartSaga(saga.orderId),
    // Also after an error: perhaps another operator was faster.
    onSettled: () => client.invalidateQueries({ queryKey: ['sagas'] }),
  })
  const needsAttention = saga.steps.some((step) => step.status === 'NEEDS_ATTENTION')

  return (
    <div className="mt-4 space-y-3">
      {needsAttention && (
        <ConfirmButton
          label="Start again"
          question="The platform tries this order again. Is the system repaired?"
          busy={restarting.isPending}
          onConfirm={() => restarting.mutate()}
        />
      )}
      {restarting.isError && <ErrorBox>{restarting.error.message}</ErrorBox>}
      {saga.restarts.map((restart) => (
        <p key={restart.requestedAt} className="text-sm text-muted">
          Started again by {restart.operator} at {showSeconds(restart.requestedAt)}
        </p>
      ))}
    </div>
  )
}
