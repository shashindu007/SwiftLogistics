import { type QueryClient, onlineManager, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useSyncExternalStore } from 'react'
import { ApiError, request } from '../api/client'
import type { DriverRoute, StopResult } from '../api/types'

const ROUTE = ['driver', 'route']
/** Only for the case that a live message is lost. */
const ASK_AGAIN = 60_000
/** With a bad network, an answer can take forever. Then the driver must be able to try again. */
const LONGEST_WAIT = 15_000
/** A picture needs more time than a few words. */
const LONGEST_UPLOAD = 60_000

/**
 * networkMode "always": without it, TanStack Query would silently wait for the network and show nothing.
 * The driver must know at once that something is not saved.
 */
export function useDriverRoute() {
  return useQuery({
    queryKey: ROUTE,
    queryFn: () => request<DriverRoute>('GET', '/driver/route', { timeout: LONGEST_WAIT }),
    refetchInterval: ASK_AGAIN,
    networkMode: 'always',
    refetchOnReconnect: true,
  })
}

export interface FinishedStop {
  orderId: string
  orderNumber: string
  result: StopResult
}

/** Sending the same result twice is safe. The server saves it once. */
export function useFinishStop() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: ({ orderId, result }: FinishedStop) =>
      request<DriverRoute>('POST', `/driver/stops/${orderId}/result`, { body: result, timeout: LONGEST_WAIT }),
    networkMode: 'always',
    onSuccess: (route) => changeRoute(client, () => route),
    onError: () => {
      // Perhaps only the answer was lost, and the result is saved. The route of the server shows it.
      client.invalidateQueries({ queryKey: ROUTE })
    },
  })
}

/**
 * Saves a photo or a signature. The picture is made inside the request, so the page can also show when this fails.
 * After that, "try again" makes the same picture again.
 */
export function useSaveProof(orderId: string) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: async (makePicture: () => Promise<Blob>) =>
      request('PUT', `/driver/stops/${orderId}/proof`, { body: await makePicture(), timeout: LONGEST_UPLOAD }),
    networkMode: 'always',
    // Without asking the server again. So on a bad network, the next step comes at once.
    onSuccess: () => changeRoute(client, (route) => ({ ...route, stops: withProof(route, orderId) })),
  })
}

/** An older answer can still be on its way, and it must not bring back the old route. */
async function changeRoute(client: QueryClient, change: (route: DriverRoute) => DriverRoute) {
  await client.cancelQueries({ queryKey: ROUTE })
  client.setQueryData<DriverRoute>(ROUTE, (route) => route && change(route))
}

function withProof(route: DriverRoute, orderId: string) {
  return route.stops.map((stop) => (stop.orderId === orderId ? { ...stop, hasProof: true } : stop))
}

/** Not after a clear "no" of the server, and not when the phone itself could not make the picture. */
export function canTryAgain(error: Error): boolean {
  return error instanceof ApiError && ![400, 404, 409, 413].includes(error.status)
}

/** What the phone knows about its own network. */
export function useIsOnline(): boolean {
  return useSyncExternalStore(
    (onChange) => onlineManager.subscribe(onChange),
    () => onlineManager.isOnline(),
  )
}
