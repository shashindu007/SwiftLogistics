import { useState } from 'react'
import { ApiError } from '../api/client'
import type { DriverRoute, DriverStop } from '../api/types'
import { StatusLabel } from '../orders/StatusLabel'
import { DELIVERY_FAILURE } from '../orders/status'
import { Button } from '../ui/Button'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { showDay } from '../ui/time'
import { StopCard } from './StopCard'
import { useAlarm } from './alarm'
import { useDriverRoute, useFinishStop, useIsOnline } from './driverApi'
import { describeChange } from './routeChanges'

/** The page for the phone of the driver. */
export function DriverPage() {
  const route = useDriverRoute()
  const isOnline = useIsOnline()

  if (route.isPending) {
    return <Loading />
  }
  return (
    // One rule for all buttons of this page: big enough for a thumb.
    <div className="mx-auto max-w-lg space-y-5 [&_button]:min-h-14">
      {(!isOnline || route.isError) && (
        <ErrorBox>
          {isOnline ? route.error?.message : 'Your phone has no network.'}
          {route.data && ' This route can be old.'}
        </ErrorBox>
      )}
      {route.data ? (
        // On the next day, the page starts again.
        <RouteOfToday key={route.data.day} route={route.data} />
      ) : (
        <Button type="button" busy={route.isFetching} onClick={() => route.refetch()}>
          Try again
        </Button>
      )}
    </div>
  )
}

function RouteOfToday({ route }: { route: DriverRoute }) {
  // The route that the driver has seen. It changes only with a tap, so a message never disappears by itself.
  const [known, setKnown] = useState(route)
  const [chosenId, setChosenId] = useState<string>()
  const finishing = useFinishStop()
  const change = describeChange(known, route)
  useAlarm(change)

  const open = route.stops.filter((stop) => !stop.finishedAt)
  const finished = route.stops.filter((stop) => stop.finishedAt)
  const current = open.find((stop) => stop.orderId === chosenId) ?? open[0]

  return (
    <>
      <div>
        <h1 className="text-2xl font-semibold">Your route</h1>
        <p className="text-muted">
          {showDay(route.day)}
          {route.stops.length > 0 && `, ${finished.length} of ${route.stops.length} stops finished`}
        </p>
      </div>
      {change && (
        <div role="alert" className="sticky top-3 z-10 rounded-lg bg-signal p-4 shadow-lg">
          <p className="text-lg font-semibold">{change}</p>
          <button
            type="button"
            className="mt-3 w-full rounded-md bg-ink font-medium text-white"
            onClick={() => setKnown(route)}
          >
            OK
          </button>
        </div>
      )}
      <NotSaved finishing={finishing} open={open} />

      {current && (
        <StopCard
          // A new card for each stop, so an open question never moves to the next stop.
          key={current.orderId}
          stop={current}
          number={numberOf(current, route)}
          isNext={current === open[0]}
          busy={finishing.isPending}
          onFinish={(result) => {
            const { orderId, orderNumber } = current
            finishing.mutate({ orderId, orderNumber, result })
          }}
        />
      )}
      {!current && (
        <p className="rounded-lg border border-dashed border-line p-10 text-center text-muted">
          {route.stops.length === 0 ? 'You have no route today.' : 'All stops are finished.'}
        </p>
      )}

      {open.length > 1 && (
        <section aria-labelledby="later">
          <h2 id="later" className="mb-2 font-semibold">
            Other stops
          </h2>
          <ol className="divide-y divide-line rounded-lg border border-line bg-white">
            {open
              .filter((stop) => stop !== current)
              .map((stop) => (
                <li key={stop.orderId}>
                  <button
                    type="button"
                    className="flex w-full items-center gap-3 px-4 py-2 text-left"
                    onClick={() => {
                      setChosenId(stop.orderId)
                      window.scrollTo({ top: 0 })
                    }}
                  >
                    <StopLine stop={stop} number={numberOf(stop, route)} />
                  </button>
                </li>
              ))}
          </ol>
        </section>
      )}
      {finished.length > 0 && (
        <section aria-labelledby="finished">
          <h2 id="finished" className="mb-2 font-semibold">
            Finished
          </h2>
          <ol className="divide-y divide-line rounded-lg border border-line bg-white">
            {finished.map((stop) => (
              <li key={stop.orderId} className="flex items-center gap-3 px-4 py-2">
                <StopLine stop={stop} number={numberOf(stop, route)} />
                <StatusLabel status={stop.status} />
              </li>
            ))}
          </ol>
        </section>
      )}
    </>
  )
}

interface NotSavedProps {
  finishing: ReturnType<typeof useFinishStop>
  open: DriverStop[]
}

/** The last result did not arrive, or the server does not accept it. */
function NotSaved({ finishing, open }: NotSavedProps) {
  const { error, variables } = finishing
  if (!error) {
    return null
  }
  const isRefused = error instanceof ApiError && [400, 404, 409].includes(error.status)
  const isOpen = open.some((stop) => stop.orderId === variables.orderId)
  if (!isRefused && !isOpen) {
    // Only the answer was lost. The result is saved.
    return null
  }
  return (
    <ErrorBox>
      <p className="text-base font-semibold">{variables.orderNumber} is not saved.</p>
      <p>{error.message}</p>
      {!isRefused && (
        <Button type="button" className="mt-3 w-full" onClick={() => finishing.mutate(variables)}>
          Try again
        </Button>
      )}
    </ErrorBox>
  )
}

function StopLine({ stop, number }: { stop: DriverStop; number: number }) {
  return (
    <>
      <span className="w-6 shrink-0 text-right text-muted tabular-nums">{number}</span>
      <span className="min-w-0 flex-1">
        <span className="block break-words">{stop.address}</span>
        {stop.priority === 'HIGH' && !stop.finishedAt && <strong className="text-sm text-danger">Urgent</strong>}
        {stop.reason && <span className="text-sm text-muted">{DELIVERY_FAILURE[stop.reason]}</span>}
      </span>
    </>
  )
}

function numberOf(stop: DriverStop, route: DriverRoute): number {
  return route.stops.indexOf(stop) + 1
}
