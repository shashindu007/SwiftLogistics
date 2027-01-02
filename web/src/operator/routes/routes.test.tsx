import { act, screen, within } from '@testing-library/react'
import { beforeEach, expect, test, vi } from 'vitest'
import type { Account, Route, RouteStop, WaitingOrder } from '../../api/types'
import { FakeServer } from '../../test/FakeServer'
import { OPERATOR, ORDER, problem } from '../../test/data'
import { openPage } from '../../test/openPage'

const DAY = '2099-01-05'
const PAGE = `/operator/routes?day=${DAY}`
const PLAN = '01a2d546-0000-7000-8000-0000000000aa'
const KAMAL = driver('01a2d546-0000-7000-8000-0000000000d1', 'Kamal')
const SUNIL = driver('01a2d546-0000-7000-8000-0000000000d2', 'Sunil')

const STOP: RouteStop = {
  orderId: '01a2d546-0000-7000-8000-00000000000b',
  orderNumber: 'ORD-1002',
  address: '5 Temple Road, Kandy',
  latitude: 7.2906,
  longitude: 80.6337,
  weightGrams: 2500,
  priority: 'NORMAL',
  status: 'READY',
}
const ROUTE: Route = {
  id: '01a2d546-0000-7000-8000-0000000000c1',
  driverId: KAMAL.id,
  driverName: 'Kamal',
  maxWeightGrams: 500_000,
  distanceMeters: 94_230,
  stops: [STOP],
}
const WAITING: WaitingOrder = {
  orderId: ORDER.id,
  orderNumber: ORDER.orderNumber,
  address: ORDER.address,
  latitude: ORDER.latitude,
  longitude: ORDER.longitude,
  weightGrams: ORDER.weightGrams,
  priority: 'HIGH',
  createdAt: ORDER.createdAt,
}

let server: FakeServer

beforeEach(() => {
  server = new FakeServer()
    .on('GET /auth/me', { status: 200, body: OPERATOR })
    .on('GET /demo/switches', problem(404, 'Not found'))
    .on('GET /drivers', { status: 200, body: [KAMAL, SUNIL] })
    .on('GET /routes/waiting-orders?size=50&problem=false', waiting([WAITING]))
    .on('GET /routes/waiting-orders?size=50&problem=true', waiting([]))
    .on(`GET /routes?day=${DAY}`, routes(ROUTE))
})

test('an operator plans a day with the free drivers', async () => {
  server
    .on(`GET /routes?day=${DAY}`, routes())
    .on('POST /routes/plan', { status: 202, body: plan('REQUESTED') })
    .on(`GET /routes/plans/${PLAN}`, { status: 200, body: { ...plan('PLANNED'), notPlanned: 3 } })
  const user = openPage(PAGE)

  expect(await screen.findByText('1 packed order is waiting for a route.')).toBeVisible()
  expect(screen.getByRole('button', { name: 'Plan routes' })).toBeDisabled()
  await user.click(screen.getByRole('checkbox', { name: 'Sunil' }))
  const weight = screen.getByRole('spinbutton', { name: 'Weight for the vehicle of Sunil in kilograms' })
  await user.clear(weight)
  await user.type(weight, '350')
  await user.click(screen.getByRole('button', { name: 'Plan routes' }))

  expect(await screen.findByText(/3 of the orders fit in no vehicle/)).toBeVisible()
  expect(server.sent('POST', '/routes/plan')[0]?.body).toEqual({
    day: DAY,
    vehicles: [{ driverId: SUNIL.id, maxWeightGrams: 350_000 }],
  })
})

test('a driver with a route on this day cannot be chosen again', async () => {
  openPage(PAGE)

  expect(await screen.findByRole('checkbox', { name: 'Sunil' })).toBeVisible()
  expect(screen.queryByRole('checkbox', { name: 'Kamal' })).not.toBeInTheDocument()
})

test('a day that is over can only be read', async () => {
  server.on('GET /routes?day=2020-01-05', routes(ROUTE))
  openPage('/operator/routes?day=2020-01-05')

  expect(await screen.findByRole('article', { name: 'Route of Kamal' })).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Plan routes' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Change driver' })).not.toBeInTheDocument()
})

test('a live message shows the new route', async () => {
  const empty = { ...ROUTE, stops: [], distanceMeters: 0, planningSince: '2027-01-02T05:00:00Z' }
  server.on(`GET /routes?day=${DAY}`, routes(empty), routes(ROUTE))
  openPage(PAGE)
  expect(await screen.findByText(/The ROS is planning this route/)).toBeVisible()

  act(() => server.liveConnections[0]?.sendMessage('route-changed', {}))

  expect(await screen.findByText('0 of 1 stops finished')).toBeVisible()
  expect(screen.getByText('94.2 km')).toBeVisible()
  expect(screen.getByRole('link', { name: 'ORD-1002' })).toHaveAttribute('href', `/operator/orders/${STOP.orderId}`)
  expect(screen.queryByText(/The ROS is planning this route/)).not.toBeInTheDocument()
})

test('an urgent order that does not fit shows the reason', async () => {
  server
    .on(`POST /routes/${ROUTE.id}/stops`, { status: 202, body: plan('REQUESTED') })
    .on(`GET /routes/plans/${PLAN}`, {
      status: 200,
      body: { ...plan('FAILED'), problem: 'The route cannot take this order' },
    })
  const user = openPage(PAGE)

  await screen.findByRole('option', { name: 'ORD-1001 (urgent), 2.5 kg, 12 Galle Road, Colombo' })
  await user.click(screen.getByRole('button', { name: 'Add to this route' }))

  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Nothing was changed. The route cannot take this order.',
  )
  expect(server.sent('POST', `/routes/${ROUTE.id}/stops`)[0]?.body).toEqual({ orderId: ORDER.id })
})

test('a route that is being planned takes no urgent order', async () => {
  server.on(`GET /routes?day=${DAY}`, routes({ ...ROUTE, planningSince: '2027-01-02T05:00:00Z' }))
  openPage(PAGE)

  expect(await screen.findByText('No route of this day can take an order.')).toBeVisible()
})

test('the operator hears when the ROS does not answer', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  try {
    server
      .on(`POST /routes/${ROUTE.id}/stops`, { status: 202, body: plan('REQUESTED') })
      .on(`GET /routes/plans/${PLAN}`, { status: 200, body: plan('REQUESTED') })
    const user = openPage(PAGE)
    // userEvent waits with setTimeout, and here this is the clock of the test.
    const click = user.setup({ advanceTimers: (ms) => vi.advanceTimersByTime(ms) })

    await click.click(await screen.findByRole('button', { name: 'Add to this route' }))
    expect(await screen.findByText('The ROS is planning …')).toBeVisible()
    await act(() => vi.advanceTimersByTimeAsync(10_000))

    expect(screen.getByText(/The ROS does not answer. We try again by ourselves/)).toBeVisible()
  } finally {
    vi.useRealTimers()
  }
})

test('another driver takes the route', async () => {
  server
    .on(`PUT /routes/${ROUTE.id}/driver`, { status: 204 })
    .on(`GET /routes?day=${DAY}`, routes(ROUTE), routes({ ...ROUTE, driverId: SUNIL.id, driverName: 'Sunil' }))
  const user = openPage(PAGE)

  await user.click(await screen.findByRole('button', { name: 'Change driver' }))

  expect(await screen.findByRole('article', { name: 'Route of Sunil' })).toBeVisible()
  expect(server.sent('PUT', `/routes/${ROUTE.id}/driver`)[0]?.body).toEqual({ driverId: SUNIL.id })
})

test('the driver cannot change after the first stop', async () => {
  server.on(`GET /routes?day=${DAY}`, routes({ ...ROUTE, stops: [{ ...STOP, finishedAt: '2027-01-02T05:00:00Z' }] }))
  openPage(PAGE)

  expect(await screen.findByText('1 of 1 stops finished')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Change driver' })).not.toBeInTheDocument()
})

test('a new driver is in the list at once', async () => {
  const nimal = driver('01a2d546-0000-7000-8000-0000000000d3', 'Nimal')
  server
    .on('GET /drivers', { status: 200, body: [KAMAL, SUNIL] }, { status: 200, body: [KAMAL, SUNIL, nimal] })
    .on('POST /drivers', { status: 201, body: nimal })
  const user = openPage(PAGE)

  await user.click(await screen.findByText('New driver'))
  await user.type(screen.getByLabelText('Name'), 'Nimal')
  await user.type(screen.getByLabelText('Email'), 'nimal@example.com')
  await user.type(screen.getByLabelText('Password'), 'a-long-password')
  await user.click(screen.getByRole('button', { name: 'Create driver' }))

  expect(await screen.findByRole('checkbox', { name: 'Nimal' })).toBeVisible()
  expect(screen.getByText('Nimal can log in now.')).toBeVisible()
})

test('orders that the ROS does not know have their own list', async () => {
  server.on(
    'GET /routes/waiting-orders?size=50&problem=true',
    waiting([{ ...WAITING, problem: 'The ROS does not know this stop' }]),
  )
  openPage(PAGE)

  const problems = await screen.findByRole('region', { name: 'Orders that cannot be planned (1)' })
  expect(within(problems).getByRole('link')).toHaveAttribute('href', `/operator/orders/${ORDER.id}`)
  expect(within(problems).getByText('The ROS does not know this stop')).toBeVisible()
})

test('only the demo mode can load a vehicle', async () => {
  server
    .on('GET /demo/switches', { status: 200, body: { CMS: 'NORMAL', WMS: 'NORMAL', ROS: 'NORMAL' } })
    .on(`POST /demo/routes/${ROUTE.id}/load`, { status: 200, body: { loaded: 1 } })
  const user = openPage(PAGE)

  await user.click(await screen.findByRole('button', { name: 'Load the vehicle (demo)' }))

  expect(server.sent('POST', `/demo/routes/${ROUTE.id}/load`)).toHaveLength(1)
})

function driver(id: string, name: string): Account {
  return { id, name, email: `${name.toLowerCase()}@example.com`, role: 'DRIVER' }
}

function plan(status: 'REQUESTED' | 'PLANNED' | 'FAILED') {
  return { id: PLAN, day: DAY, status, notPlanned: 0, requestedAt: '2027-01-02T05:00:00Z' }
}

function routes(...items: Route[]) {
  return { status: 200, body: { day: DAY, start: { latitude: 6.9271, longitude: 79.8612 }, routes: items } }
}

function waiting(items: WaitingOrder[]) {
  return { status: 200, body: { items, page: 0, size: 50, total: items.length } }
}
