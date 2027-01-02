import { useState } from 'react'
import { Link } from 'react-router'
import type { DayRoutes, Route, RouteStop } from '../../api/types'
import { StatusLabel } from '../../orders/StatusLabel'
import { DELIVERY_FAILURE } from '../../orders/status'
import { showMinutes } from '../../ui/time'
import { showKilograms, showKilometers } from '../../ui/units'
import { useIsDemo } from '../operatorApi'
import { ChangeDriver } from './ChangeDriver'
import { LoadVehicle } from './LoadVehicle'
import { RouteMap } from './RouteMap'

interface Props {
  route: Route
  start: DayRoutes['start']
  /** The drivers that have a route on this day. */
  busyDrivers: Set<string>
  /** False when the day is over. */
  canChange: boolean
  openAtFirst: boolean
}

/** The route of one driver. The map exists only while the card is open. */
export function RouteCard({ route, start, busyDrivers, canChange, openAtFirst }: Props) {
  const [isOpen, setIsOpen] = useState(openAtFirst)
  const isDemo = useIsDemo()
  const finished = route.stops.filter((stop) => stop.finishedAt).length
  const weight = route.stops.reduce((sum, stop) => sum + stop.weightGrams, 0)

  return (
    <article aria-label={`Route of ${route.driverName}`} className="rounded-lg border border-line bg-white">
      <button
        type="button"
        aria-expanded={isOpen}
        onClick={() => setIsOpen(!isOpen)}
        className="flex w-full flex-wrap items-center gap-x-6 gap-y-1 px-5 py-4 text-left hover:bg-paper"
      >
        <span className="font-semibold">{route.driverName}</span>
        {route.stops.length > 0 && (
          <span className="flex flex-wrap gap-x-6 text-sm text-muted tabular-nums">
            <span>
              {finished} of {route.stops.length} stops finished
            </span>
            <span>{showKilometers(route.distanceMeters)}</span>
            <span>
              {showKilograms(weight)} of {showKilograms(route.maxWeightGrams)}
            </span>
          </span>
        )}
        <span aria-hidden="true" className="ml-auto text-muted">
          {isOpen ? '−' : '+'}
        </span>
      </button>
      {route.planningSince && (
        <p className="border-t border-line bg-signal/15 px-5 py-2 text-sm">
          The ROS is planning this route since {showMinutes(route.planningSince)}.
        </p>
      )}
      {isOpen && route.stops.length > 0 && (
        <div className="space-y-5 border-t border-line p-5">
          <div className="grid gap-5 md:grid-cols-2">
            <RouteMap start={start} stops={route.stops} />
            <Stops stops={route.stops} />
          </div>
          <div className="flex flex-wrap items-end gap-x-8 gap-y-4">
            {canChange && finished === 0 && <ChangeDriver routeId={route.id} busyDrivers={busyDrivers} />}
            {isDemo && route.stops.some((stop) => stop.status === 'READY') && <LoadVehicle routeId={route.id} />}
          </div>
        </div>
      )}
    </article>
  )
}

/** The numbers are the same as on the map. */
function Stops({ stops }: { stops: RouteStop[] }) {
  return (
    <ol className="max-h-80 divide-y divide-line overflow-auto rounded-md border border-line">
      {stops.map((stop, index) => (
        <li key={stop.orderId} className={`flex items-center gap-3 px-3 py-2 ${stop.status === 'DELIVERED' ? 'opacity-60' : ''}`}>
          <span className="w-6 shrink-0 text-right text-sm text-muted tabular-nums">{index + 1}</span>
          <span className="min-w-0 flex-1">
            <Link to={`/operator/orders/${stop.orderId}`} className="font-mono text-sm font-medium text-brand underline">
              {stop.orderNumber}
            </Link>
            {stop.priority === 'HIGH' && <strong className="ml-2 text-xs text-danger">Urgent</strong>}
            <span className="block truncate text-sm text-muted">{stop.address}</span>
            {stop.reason && (
              <span className="block text-sm break-words text-danger">
                {DELIVERY_FAILURE[stop.reason]}
                {stop.note && `: ${stop.note}`}
              </span>
            )}
          </span>
          <StatusLabel status={stop.status} />
        </li>
      ))}
    </ol>
  )
}
