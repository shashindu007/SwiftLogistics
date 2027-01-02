import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { FailureMode, LegacySystem, Switches } from '../api/types'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { SWITCHES, setSwitch, useSwitches } from './operatorApi'

const SYSTEMS: LegacySystem[] = ['CMS', 'WMS', 'ROS']

const MODES: Record<FailureMode, { label: string; meaning: string }> = {
  NORMAL: { label: 'Works', meaning: 'Everything is normal.' },
  DOWN: { label: 'Down', meaning: 'It does not work at all.' },
  SLOW: { label: 'Slow', meaning: 'Its answer comes too late.' },
  REFUSE: { label: 'Refuses', meaning: 'It says no to every new order. Cancelling works.' },
  LOSE_ANSWER: { label: 'Loses answers', meaning: 'It does its work, but its answer never arrives.' },
}

export function DemoPage() {
  const switches = useSwitches()

  return (
    <>
      <h1 className="text-2xl font-semibold">Demo</h1>
      <p className="mt-2 mb-6 max-w-2xl text-sm text-muted">
        Break and repair the three simulated systems, and watch what happens to the orders.
      </p>
      {switches.isPending && <Loading />}
      {switches.isError && <ErrorBox>{switches.error.message}</ErrorBox>}
      {switches.data && (
        <div className="space-y-6">
          {SYSTEMS.map((system) => (
            <Switch key={system} system={system} mode={switches.data[system]} />
          ))}
        </div>
      )}
    </>
  )
}

function Switch({ system, mode }: { system: LegacySystem; mode: FailureMode }) {
  const client = useQueryClient()
  const switching = useMutation({
    mutationFn: (next: FailureMode) => setSwitch(system, next),
    onSuccess: (now) => client.setQueryData<Switches>(SWITCHES, now),
  })

  return (
    <fieldset disabled={switching.isPending} className="rounded-lg border border-line bg-white p-4">
      <legend className="px-1 font-semibold">{system}</legend>
      <div className="flex flex-wrap gap-2">
        {(Object.keys(MODES) as FailureMode[]).map((each) => (
          <label
            key={each}
            className={`flex min-h-11 cursor-pointer items-center gap-2 rounded-md border px-4 ${checkedColor(each, mode)}`}
          >
            <input
              type="radio"
              name={system}
              checked={each === mode}
              onChange={() => switching.mutate(each)}
              className="accent-current"
            />
            {MODES[each].label}
          </label>
        ))}
      </div>
      <p className="mt-3 text-sm text-muted">{MODES[mode].meaning}</p>
      {switching.isError && <ErrorBox>{switching.error.message}</ErrorBox>}
    </fieldset>
  )
}

function checkedColor(each: FailureMode, mode: FailureMode): string {
  if (each !== mode) {
    return 'border-line'
  }
  return mode === 'NORMAL' ? 'border-brand bg-brand/10 text-brand' : 'border-danger bg-danger/10 text-danger'
}
