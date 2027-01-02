import type { DriverRoute } from '../api/types'

/**
 * Compares the route that the driver knows with the route of now. Returns one sentence, or nothing when it is the same.
 * It compares the data and not the live messages, so a lost message or a phone that was asleep changes nothing.
 */
export function describeChange(known: DriverRoute, now: DriverRoute): string | undefined {
  const added = now.stops.filter((stop) => !has(known, stop.orderId))
  const gone = known.stops.some((stop) => !has(now, stop.orderId))

  if (gone && now.stops.length === 0) {
    return 'Another driver has your route now.'
  }
  if (added.length > 0 && (gone || known.stops.length === 0)) {
    return `You have a new route with ${count(now.stops.length, 'stop')}.`
  }
  if (added.length > 0) {
    const kind = added.every((stop) => stop.priority === 'HIGH') ? 'urgent order' : 'new order'
    return `Your route has changed: ${count(added.length, kind)}.`
  }
  return orderOfOpenStops(known, now) === orderOfOpenStops(now, now)
    ? undefined
    : 'The order of your stops has changed.'
}

function has(route: DriverRoute, orderId: string): boolean {
  return route.stops.some((stop) => stop.orderId === orderId)
}

/** Only the stops that are still open now. What is finished is not interesting any more. */
function orderOfOpenStops(route: DriverRoute, now: DriverRoute): string {
  const open = new Set(now.stops.filter((stop) => !stop.finishedAt).map((stop) => stop.orderId))
  return route.stops
    .map((stop) => stop.orderId)
    .filter((id) => open.has(id))
    .join()
}

function count(number: number, thing: string): string {
  return `${number} ${thing}${number === 1 ? '' : 's'}`
}
