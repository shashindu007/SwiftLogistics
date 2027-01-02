import { onlineManager, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useSyncExternalStore } from 'react'
import { request } from '../api/client'
import type { DriverRoute, StopResult } from '../api/types'

const ROUTE = ['driver', 'route']
/** Only for the case that a live message is lost. */
const ASK_AGAIN = 60_000
/** With a bad network, an answer can take forever. Then the driver must be able to try again. */
const LONGEST_WAIT = 15_000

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
    onSuccess: async (route) => {
      // An older answer can still be on its way, and it must not bring back the old route.
      await client.cancelQueries({ queryKey: ROUTE })
      client.setQueryData(ROUTE, route)
    },
    onError: () => {
      // Perhaps only the answer was lost, and the result is saved. The route of the server shows it.
      client.invalidateQueries({ queryKey: ROUTE })
    },
  })
}

/** What the phone knows about its own network. */
export function useIsOnline(): boolean {
  return useSyncExternalStore(
    (onChange) => onlineManager.subscribe(onChange),
    () => onlineManager.isOnline(),
  )
}
