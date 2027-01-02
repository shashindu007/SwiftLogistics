import { act, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, test, vi } from 'vitest'
import type { Account, DriverRoute, DriverStop } from '../api/types'
import { BROKEN, FakeServer } from '../test/FakeServer'
import { problem } from '../test/data'
import { openPage } from '../test/openPage'
import { describeChange } from './routeChanges'

const DRIVER: Account = {
  id: '01a2d546-0000-7000-8000-0000000000d1',
  email: 'kamal@example.com',
  name: 'Kamal',
  role: 'DRIVER',
}
const KANDY = stop('1', '5 Temple Road, Kandy')
const GALLE = stop('2', '1 Fort, Galle')
const URGENT = { ...stop('3', '8 Lake Road, Gampaha'), priority: 'HIGH' as const }
const FINISHED_AT = '2027-01-02T05:00:00Z'
const KANDY_DONE: DriverStop = { ...KANDY, status: 'DELIVERED', finishedAt: FINISHED_AT }
const RESULT = `/driver/stops/${KANDY.orderId}/result`

let server: FakeServer

beforeEach(() => {
  server = new FakeServer()
    .on('GET /auth/me', { status: 200, body: DRIVER })
    .on('GET /driver/route', answer(KANDY, GALLE))
})

test('the next stop is on top, with everything that the driver needs', async () => {
  server.on('GET /driver/route', answer({ ...KANDY, note: 'Ring twice' }, GALLE))
  openPage('/driver')

  const next = within(await screen.findByRole('region', { name: 'Next stop' }))
  expect(next.getByText('5 Temple Road, Kandy')).toBeVisible()
  expect(next.getByText('Nimal Perera')).toBeVisible()
  expect(next.getByText('Ring twice')).toBeVisible()
  expect(next.getByRole('link', { name: 'Open the map' })).toHaveAttribute(
    'href',
    'https://www.google.com/maps/dir/?api=1&destination=7.29,80.63',
  )
  expect(within(screen.getByRole('region', { name: 'Other stops' })).getByText('1 Fort, Galle')).toBeVisible()
})

test('a delivery needs a second tap, and then the next stop comes', async () => {
  server.on(`POST ${RESULT}`, answer(KANDY_DONE, GALLE))
  const user = openPage('/driver')

  await user.click(await screen.findByRole('button', { name: 'Delivered' }))
  expect(server.sent('POST', RESULT)).toHaveLength(0)
  await user.click(screen.getByRole('button', { name: 'Yes, delivered' }))

  expect(await screen.findByText(/1 of 2 stops finished/)).toBeVisible()
  expect(within(screen.getByRole('region', { name: 'Next stop' })).getByText('1 Fort, Galle')).toBeVisible()
  expect(within(screen.getByRole('region', { name: 'Finished' })).getByText('Delivered')).toBeVisible()
  expect(server.sent('POST', RESULT)[0]?.body).toEqual({ result: 'DELIVERED' })
})

test('a failed delivery has a reason and a note', async () => {
  const failed: DriverStop = { ...KANDY_DONE, status: 'DELIVERY_FAILED', reason: 'WRONG_ADDRESS' }
  server.on(`POST ${RESULT}`, answer(failed, GALLE))
  const user = openPage('/driver')

  await user.click(await screen.findByRole('button', { name: 'Not delivered' }))
  await user.click(screen.getByRole('button', { name: 'Save as not delivered' }))
  expect(server.sent('POST', RESULT), 'without a reason').toHaveLength(0)
  await user.click(screen.getByRole('radio', { name: 'The address is wrong' }))
  await user.type(screen.getByLabelText('Note for the office'), 'There is no number 5')
  await user.click(screen.getByRole('button', { name: 'Save as not delivered' }))

  const finished = await screen.findByRole('region', { name: 'Finished' })
  expect(within(finished).getByText('The address is wrong')).toBeVisible()
  expect(server.sent('POST', RESULT)[0]?.body).toEqual({
    result: 'FAILED',
    reason: 'WRONG_ADDRESS',
    note: 'There is no number 5',
  })
})

test('without a network, nothing looks delivered, and the driver can try again', async () => {
  server.on(`POST ${RESULT}`, BROKEN, answer(KANDY_DONE, GALLE))
  const user = openPage('/driver')
  await user.click(await screen.findByRole('button', { name: 'Delivered' }))
  await user.click(screen.getByRole('button', { name: 'Yes, delivered' }))

  expect(await screen.findByText('ORD-1 is not saved.')).toBeVisible()
  expect(screen.getByText(/0 of 2 stops finished/)).toBeVisible()
  await user.click(screen.getByRole('button', { name: 'Try again' }))

  expect(await screen.findByText(/1 of 2 stops finished/)).toBeVisible()
  expect(screen.queryByText('ORD-1 is not saved.')).not.toBeInTheDocument()
  expect(server.sent('POST', RESULT).map((request) => request.body)).toEqual([
    { result: 'DELIVERED' },
    { result: 'DELIVERED' },
  ])
})

test('when only the answer was lost, the page sees that the result is saved', async () => {
  server
    .on(`POST ${RESULT}`, BROKEN)
    .on('GET /driver/route', answer(KANDY, GALLE), answer(KANDY, GALLE), answer(KANDY_DONE, GALLE))
  const user = openPage('/driver')
  await user.click(await screen.findByRole('button', { name: 'Delivered' }))
  await user.click(screen.getByRole('button', { name: 'Yes, delivered' }))
  act(() => server.liveConnections[0]?.sendMessage('order-changed', { id: KANDY.orderId }))

  expect(await screen.findByText(/1 of 2 stops finished/)).toBeVisible()
  expect(screen.queryByText('ORD-1 is not saved.')).not.toBeInTheDocument()
})

test('a clear no of the server cannot be tried again', async () => {
  server.on(`POST ${RESULT}`, problem(409, 'This stop already has another result'))
  const user = openPage('/driver')
  await user.click(await screen.findByRole('button', { name: 'Delivered' }))
  await user.click(screen.getByRole('button', { name: 'Yes, delivered' }))

  expect(await screen.findByText('This stop already has another result')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
})

test('a package that is not on the vehicle has no buttons until it is loaded', async () => {
  server.on('GET /driver/route', answer({ ...KANDY, status: 'READY' }), answer(KANDY))
  openPage('/driver')
  expect(await screen.findByText('This package is not on the vehicle yet.')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Delivered' })).not.toBeInTheDocument()

  act(() => server.liveConnections[0]?.sendMessage('order-changed', { id: KANDY.orderId }))

  expect(await screen.findByRole('button', { name: 'Delivered' })).toBeVisible()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

test('an urgent order is announced until the driver taps OK', async () => {
  const vibrate = vi.fn()
  Object.defineProperty(navigator, 'vibrate', { value: vibrate, configurable: true })
  server.on('GET /driver/route', answer(KANDY, GALLE), answer(URGENT, KANDY, GALLE))
  const user = openPage('/driver')
  await screen.findByRole('region', { name: 'Next stop' })
  expect(vibrate).not.toHaveBeenCalled()

  act(() => server.liveConnections[0]?.sendMessage('route-changed', {}))

  expect(await screen.findByRole('alert')).toHaveTextContent('Your route has changed: 1 urgent order.')
  expect(vibrate).toHaveBeenCalledOnce()
  await user.click(screen.getByRole('button', { name: 'OK' }))
  await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
  expect(within(screen.getByRole('region', { name: 'Next stop' })).getByText('8 Lake Road, Gampaha')).toBeVisible()
})

test('the driver can choose another stop', async () => {
  vi.stubGlobal('scrollTo', vi.fn())
  const user = openPage('/driver')

  await user.click(await screen.findByRole('button', { name: /1 Fort, Galle/ }))

  expect(within(screen.getByRole('region', { name: 'Chosen stop' })).getByText('1 Fort, Galle')).toBeVisible()
})

test.each([
  ['nothing', [KANDY, GALLE], [KANDY, GALLE], undefined],
  ['a finished stop', [KANDY, GALLE], [KANDY_DONE, GALLE], undefined],
  ['a loaded package', [{ ...KANDY, status: 'READY' as const }], [KANDY], undefined],
  ['one urgent order', [KANDY], [KANDY, URGENT], 'Your route has changed: 1 urgent order.'],
  ['two orders', [KANDY], [GALLE, KANDY, URGENT], 'Your route has changed: 2 new orders.'],
  ['another order of the stops', [KANDY, GALLE], [GALLE, KANDY], 'The order of your stops has changed.'],
  ['a first route', [], [KANDY], 'You have a new route with 1 stop.'],
  ['the route of a colleague', [KANDY], [GALLE, URGENT], 'You have a new route with 2 stops.'],
  ['a colleague takes the route', [KANDY, GALLE], [], 'Another driver has your route now.'],
])('the message for %s', (_, known, now, message) => {
  expect(describeChange(route(...known), route(...now))).toBe(message)
})

function stop(number: string, address: string): DriverStop {
  return {
    orderId: `01a2d546-0000-7000-8000-00000000000${number}`,
    orderNumber: `ORD-${number}`,
    recipientName: 'Nimal Perera',
    address,
    latitude: 7.29,
    longitude: 80.63,
    product: 'Tea set',
    quantity: 2,
    weightGrams: 1200,
    priority: 'NORMAL',
    status: 'OUT_FOR_DELIVERY',
  }
}

function route(...stops: DriverStop[]): DriverRoute {
  return { day: '2027-01-02', stops }
}

function answer(...stops: DriverStop[]) {
  return { status: 200, body: route(...stops) }
}
