import { useMutation } from '@tanstack/react-query'
import { type FormEvent, useState } from 'react'
import type { Account } from '../../api/types'
import { Button } from '../../ui/Button'
import { ErrorBox } from '../../ui/ErrorBox'
import { planDay } from './routeApi'

const USUAL_WEIGHT = 500

interface Props {
  day: string
  /** Only the drivers without a route on this day. */
  drivers: Account[]
  canPlan: boolean
  onPlan: (planId: string) => void
}

/** Choose the drivers and how much their vehicles can carry. */
export function PlanDay({ day, drivers, canPlan, onPlan }: Props) {
  const [chosen, setChosen] = useState<string[]>([])
  const planning = useMutation({
    mutationFn: planDay,
    onSuccess: (plan) => onPlan(plan.id),
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    planning.mutate({
      day,
      vehicles: chosen.map((driverId) => ({
        driverId,
        maxWeightGrams: Math.round(Number(form.get(driverId)) * 1000),
      })),
    })
  }

  function choose(driverId: string, isChosen: boolean) {
    setChosen((old) => (isChosen ? [...old, driverId] : old.filter((each) => each !== driverId)))
  }

  if (drivers.length === 0) {
    return <p className="text-sm">No driver is free on this day.</p>
  }
  return (
    <form onSubmit={submit} className="space-y-4">
      <ul className="max-h-72 divide-y divide-line overflow-auto rounded-md border border-line">
        {drivers.map((driver) => (
          <li key={driver.id} className="flex items-center gap-3 px-3">
            <label className="flex min-h-12 min-w-0 flex-1 cursor-pointer items-center gap-3">
              <input
                type="checkbox"
                checked={chosen.includes(driver.id)}
                onChange={(event) => choose(driver.id, event.target.checked)}
                className="size-5 shrink-0 accent-brand"
              />
              <span className="truncate" title={driver.email}>
                {driver.name}
              </span>
            </label>
            {chosen.includes(driver.id) && (
              <label className="flex items-center gap-2 text-sm">
                <input
                  type="number"
                  name={driver.id}
                  aria-label={`Weight for the vehicle of ${driver.name} in kilograms`}
                  min={1}
                  max={100_000}
                  defaultValue={USUAL_WEIGHT}
                  required
                  className="w-24 rounded-md border border-line px-2 py-1.5 text-right tabular-nums"
                />
                kg
              </label>
            )}
          </li>
        ))}
      </ul>
      {planning.isError && <ErrorBox>{planning.error.message}</ErrorBox>}
      <Button busy={planning.isPending} disabled={!canPlan || chosen.length === 0}>
        Plan routes
      </Button>
      {chosen.length === 0 && <span className="ml-3 text-sm text-muted">Choose at least one driver.</span>}
    </form>
  )
}
