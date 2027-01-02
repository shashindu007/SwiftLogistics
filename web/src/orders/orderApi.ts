import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { request } from '../api/client'
import type { NewOrder, Order, OrderPage, Timeline } from '../api/types'

const PAGE_SIZE = 20
/** Live updates show a change at once. This slow question is only for the case that a live message is lost. */
const ASK_AGAIN = 60_000

/** The first page has the number 0. */
export function useOrders(page: number) {
  return useQuery({
    queryKey: ['orders', 'list', page],
    queryFn: () => request<OrderPage>('GET', `/orders?page=${page}&size=${PAGE_SIZE}`),
    refetchInterval: ASK_AGAIN,
    // The old page stays on the screen until the next one is here.
    placeholderData: keepPreviousData,
  })
}

export function useOrder(id: string) {
  return useQuery({
    queryKey: ['orders', id],
    queryFn: () => request<Order>('GET', `/orders/${id}`),
    refetchInterval: ASK_AGAIN,
  })
}

export function useTimeline(id: string) {
  return useQuery({
    queryKey: ['orders', id, 'timeline'],
    queryFn: () => request<Timeline>('GET', `/orders/${id}/timeline`),
    refetchInterval: ASK_AGAIN,
  })
}

/** The same key again means: this is the same order, and not a second one. */
export function submitOrder(idempotencyKey: string, order: NewOrder): Promise<Order> {
  return request<Order>('POST', '/orders', { body: order, headers: { 'Idempotency-Key': idempotencyKey } })
}
