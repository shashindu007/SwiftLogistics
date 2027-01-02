import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import type { Route } from '../../api/types'
import { ErrorBox } from '../../ui/ErrorBox'
import { Loading } from '../../ui/Loading'
import { TextField } from '../../ui/TextField'
import { showDay, today } from '../../ui/time'
import { NewDriver } from './NewDriver'
import { PlanDay } from './PlanDay'
import { PlanState } from './PlanState'
import { RouteCard } from './RouteCard'
import { UrgentOrder } from './UrgentOrder'
import { useDayRoutes, useDrivers, useWaitingOrders } from './routeApi'

/** With more routes, the page opens with closed cards. Many maps at once are slow. */
const MOST_OPEN_CARDS = 3

/** The operator plans a day, looks at its routes and changes them. */
export function RoutesPage() {
  const [search, setSearch] = useSearchParams()
  const day = search.get('day') ?? today()
  const isOver = day < today()
  const routes = useDayRoutes(day)
  // The last plan that was requested on this page, for a whole day or for one more order.
  const [planId, setPlanId] = useState<string>()

  function chooseDay(newDay: string) {
    if (newDay !== '') {
      setPlanId(undefined)
      setSearch({ day: newDay })
    }
  }

  return (
    <>
      <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <h1 className="text-2xl font-semibold">Routes</h1>
        <TextField label="Day" type="date" value={day} onChange={(event) => chooseDay(event.target.value)} />
      </div>
      {planId && <PlanState key={planId} id={planId} />}

      {routes.isPending && <Loading />}
      {routes.isError && <ErrorBox>{routes.error.message} The routes can be old.</ErrorBox>}
      {routes.data && (
        <div className="space-y-10">
          {!isOver && <PlanSection day={day} routes={routes.data.routes} onPlan={setPlanId} />}
          <section aria-labelledby="routes">
            <h2 id="routes" className="mb-4 font-semibold">
              {showDay(day)}
            </h2>
            {routes.data.routes.length === 0 && (
              <p className="rounded-lg border border-dashed border-line p-10 text-center text-muted">
                There are no routes for this day.
              </p>
            )}
            <div className="space-y-4">
              {routes.data.routes.map((route) => (
                <RouteCard
                  key={route.id}
                  route={route}
                  start={routes.data.start}
                  busyDrivers={driversOf(routes.data.routes)}
                  canChange={!isOver}
                  openAtFirst={routes.data.routes.length <= MOST_OPEN_CARDS}
                />
              ))}
            </div>
          </section>
          <OrdersWithProblem />
        </div>
      )}
    </>
  )
}

interface PlanSectionProps {
  day: string
  routes: Route[]
  onPlan: (planId: string) => void
}

function PlanSection({ day, routes, onPlan }: PlanSectionProps) {
  const drivers = useDrivers()
  const waiting = useWaitingOrders(false)
  const error = drivers.error ?? waiting.error
  const busy = driversOf(routes)

  return (
    <div className="grid items-start gap-6 md:grid-cols-2">
      {error && <ErrorBox>{error.message}</ErrorBox>}
      {drivers.data && waiting.data && (
        <>
          <section aria-labelledby="plan" className="rounded-lg border border-line bg-white p-5">
            <h2 id="plan" className="font-semibold">
              Plan routes
            </h2>
            <p className="mt-1 mb-4 text-sm text-muted">{waitingText(waiting.data.total)}</p>
            <PlanDay
              // After a plan, other drivers are free. So the form starts again.
              key={day + [...busy].join()}
              day={day}
              drivers={drivers.data.filter((driver) => !busy.has(driver.id))}
              canPlan={waiting.data.total > 0}
              onPlan={onPlan}
            />
            <NewDriver />
          </section>
          <section aria-labelledby="urgent" className="rounded-lg border border-line bg-white p-5">
            <h2 id="urgent" className="font-semibold">
              Urgent order
            </h2>
            <p className="mt-1 mb-4 text-sm text-muted">
              Put one more order on a route that is already planned. Finished stops do not move.
            </p>
            <UrgentOrder orders={waiting.data.items} routes={routes} onPlan={onPlan} />
          </section>
        </>
      )}
    </div>
  )
}

/** The ROS does not know these orders, so no plan can take them. A person must look at them. */
function OrdersWithProblem() {
  const orders = useWaitingOrders(true)
  if (!orders.data || orders.data.total === 0) {
    return null
  }
  return (
    <section aria-labelledby="problems">
      <h2 id="problems" className="font-semibold text-danger">
        Orders that cannot be planned ({orders.data.total})
      </h2>
      <ul className="mt-3 max-h-80 divide-y divide-line overflow-auto rounded-lg border border-line bg-white">
        {orders.data.items.map((order) => (
          <li key={order.orderId}>
            <Link
              to={`/operator/orders/${order.orderId}`}
              className="flex flex-wrap items-center gap-x-5 gap-y-1 px-4 py-3 hover:bg-paper"
            >
              <span className="font-mono text-sm font-medium">{order.orderNumber}</span>
              <span className="text-sm text-muted">{order.problem}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}

function driversOf(routes: Route[]): Set<string> {
  return new Set(routes.map((route) => route.driverId))
}

function waitingText(count: number): string {
  if (count === 0) {
    return 'No packed order is waiting for a route.'
  }
  return count === 1 ? '1 packed order is waiting for a route.' : `${count} packed orders are waiting for a route.`
}
