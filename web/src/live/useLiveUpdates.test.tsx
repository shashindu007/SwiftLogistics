import { act, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { FakeServer } from '../test/FakeServer'
import { CLIENT, ORDER, problem } from '../test/data'
import { openPage } from '../test/openPage'

const ORDER_PATH = `/orders/${ORDER.id}`

let server: FakeServer

beforeEach(async () => {
  server = new FakeServer()
    .on('GET /auth/me', { status: 200, body: CLIENT })
    .on(`GET ${ORDER_PATH}`, { status: 200, body: ORDER })
    .on(`GET ${ORDER_PATH}/timeline`, { status: 200, body: [{ status: 'RECEIVED', at: ORDER.createdAt }] })
  openPage(ORDER_PATH)
  await screen.findByRole('heading', { name: 'ORD-1001' })
})

afterEach(() => {
  vi.useRealTimers()
})

test('a message loads the order again', async () => {
  expect(server.liveConnections.map((connection) => connection.url)).toEqual(['/api/v1/stream'])
  orderIsNow('READY')

  act(() => live().sendMessage('order-changed', { id: ORDER.id }))

  expect(await screen.findByText('Ready')).toBeVisible()
})

test('a message about another order does not load this order', async () => {
  act(() => live().sendMessage('order-changed', { id: 'another-order' }))
  await new Promise((resolve) => setTimeout(resolve, 200))

  expect(server.sent('GET', ORDER_PATH)).toHaveLength(1)
})

test('a new connection loads everything again, because messages were perhaps lost', async () => {
  orderIsNow('CONFIRMED')

  act(() => live().onopen?.())

  expect(await screen.findByText('Confirmed')).toBeVisible()
})

test('hundreds of messages cause only one load for each second', async () => {
  act(() => {
    for (let i = 0; i < 300; i++) {
      live().sendMessage('order-changed', { id: ORDER.id })
    }
  })
  await new Promise((resolve) => setTimeout(resolve, 1_500))

  // One at the start of the page, one for the first message, and one for all the others.
  expect(server.sent('GET', ORDER_PATH)).toHaveLength(3)
})

test('when the login has ended, the connection closes and the login form appears', async () => {
  server.on('GET /auth/me', problem(401, 'Please log in'))

  act(() => live().refuse())

  expect(await screen.findByRole('heading', { name: 'Your login has ended' })).toBeVisible()
  expect(server.liveConnections).toHaveLength(1)
})

test('after another error, the page opens a new connection by itself', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })

  act(() => live().refuse())
  await vi.advanceTimersByTimeAsync(5_000)

  await waitFor(() => expect(server.liveConnections).toHaveLength(2))
  expect(screen.getByRole('heading', { name: 'ORD-1001' })).toBeVisible()
})

test('when the sign of life stays away, the page opens a new connection', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  // The first timer started before the fake clock. This message starts a new one.
  act(() => live().sendMessage('alive', {}))

  await vi.advanceTimersByTimeAsync(30_000)
  act(() => live().sendMessage('alive', {}))
  await vi.advanceTimersByTimeAsync(30_000)
  expect(server.liveConnections).toHaveLength(1)

  await vi.advanceTimersByTimeAsync(15_000)
  expect(server.liveConnections).toHaveLength(2)
  expect(server.liveConnections[0]?.readyState).toBe(2)
})

function live() {
  const connection = server.liveConnections.at(-1)
  if (!connection) {
    throw new Error('The page has no live connection')
  }
  return connection
}

function orderIsNow(status: typeof ORDER.status) {
  server.on(`GET ${ORDER_PATH}`, { status: 200, body: { ...ORDER, status } })
}
