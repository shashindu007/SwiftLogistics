import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { request } from '../../api/client'
import type { Account, DayRoutes, NewAccount, NewRoutePlan, RoutePlan, WaitingOrderPage } from '../../api/types'

/** Only for the case that a live message is lost. */
const ASK_AGAIN = 60_000
const ASK_AGAIN_WHILE_PLANNING = 5_000

/** The day as text, for example 2027-01-05. */
export function useDayRoutes(day: string) {
  return useQuery({
    queryKey: ['routes', 'day', day],
    queryFn: () => request<DayRoutes>('GET', `/routes?day=${encodeURIComponent(day)}`),
    refetchInterval: ASK_AGAIN,
  })
}

/** Only the first 50, urgent ones first. The total counts all. */
export function useWaitingOrders(withProblem: boolean) {
  return useQuery({
    queryKey: ['routes', 'waiting', withProblem],
    queryFn: () => request<WaitingOrderPage>('GET', `/routes/waiting-orders?size=50&problem=${withProblem}`),
    refetchInterval: ASK_AGAIN,
    placeholderData: keepPreviousData,
  })
}

export function useRoutePlan(id: string) {
  return useQuery({
    queryKey: ['routes', 'plan', id],
    queryFn: () => request<RoutePlan>('GET', `/routes/plans/${id}`),
    refetchInterval: (query) => (query.state.data?.status === 'REQUESTED' ? ASK_AGAIN_WHILE_PLANNING : false),
  })
}

export const DRIVERS = ['drivers']

export function useDrivers() {
  return useQuery({
    queryKey: DRIVERS,
    queryFn: () => request<Account[]>('GET', '/drivers'),
  })
}

export function createDriver(account: NewAccount) {
  return request<Account>('POST', '/drivers', { body: account })
}

export function planDay(plan: NewRoutePlan) {
  return request<RoutePlan>('POST', '/routes/plan', { body: plan })
}

export function addUrgentOrder(routeId: string, orderId: string) {
  return request<RoutePlan>('POST', `/routes/${routeId}/stops`, { body: { orderId } })
}

export function changeDriver(routeId: string, driverId: string) {
  return request('PUT', `/routes/${routeId}/driver`, { body: { driverId } })
}

/** Only in demo mode: plays the worker who loads the vehicle. */
export function loadVehicle(routeId: string) {
  return request<{ loaded: number }>('POST', `/demo/routes/${routeId}/load`)
}
