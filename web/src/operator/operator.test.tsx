import { act, screen, within } from '@testing-library/react'
import { beforeEach, expect, test } from 'vitest'
import type { Step } from '../api/types'
import { FakeServer } from '../test/FakeServer'
import { OPERATOR, ORDER, problem } from '../test/data'
import { openPage } from '../test/openPage'

const SAGA = `/sagas/${ORDER.id}`
const SWITCHES = { CMS: 'NORMAL', WMS: 'NORMAL', ROS: 'NORMAL' }
const LETTER = {
  id: '01a2d546-0000-7000-8000-0000000000ff',
  queue: 'integration.order-received',
  reason: 'delivery_limit',
  content: '{"type": "order.received"}',
  size: 26,
  times: 2,
  arrivedAt: '2027-01-02T05:00:00Z',
}

let server: FakeServer

beforeEach(() => {
  server = new FakeServer()
    .on('GET /auth/me', { status: 200, body: OPERATOR })
    .on('GET /demo/switches', problem(404, 'Not found'))
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: ORDER })
    .on(`GET /orders/${ORDER.id}/timeline`, { status: 200, body: [{ status: 'RECEIVED', at: ORDER.createdAt }] })
})

// The test browser has no CSS. So between two blocks there can be a space or not.
test('the overview shows what an operator must do', async () => {
  const step = { ...stepWith('NEEDS_ATTENTION'), orderId: ORDER.id, orderNumber: ORDER.orderNumber }
  server
    .on('GET /sagas?page=0&size=20', pageOf([step], 7))
    .on('GET /sagas?page=0&size=20&status=NEEDS_ATTENTION', pageOf([step], 2))
    .on('GET /dead-letters?page=0&size=20', pageOf([], 0))
  openPage('/operator')

  expect(await screen.findByRole('link', { name: /2\s*need attention/ })).toHaveAttribute(
    'href',
    '/operator?show=attention',
  )
  expect(await screen.findByRole('link', { name: /5\s*wait for a system/ })).toBeVisible()
  expect(await screen.findByRole('link', { name: /0\s*dead letters/ })).toBeVisible()
  expect(screen.getByRole('link', { name: /ORD-1001\s*WMS\s*Needs attention/ })).toHaveAttribute(
    'href',
    `/operator/orders/${ORDER.id}`,
  )
})

test('an operator starts a stuck order again, but only after a question', async () => {
  const restart = { operator: 'First operator', requestedAt: '2027-01-02T06:00:00Z' }
  server
    .on(`GET ${SAGA}`, sagaWith('NEEDS_ATTENTION'), sagaWith('NEEDS_ATTENTION', [restart]))
    .on(`POST ${SAGA}/retry`, { status: 202 })
  const user = openPage(`/operator/orders/${ORDER.id}`)

  await user.click(await screen.findByRole('button', { name: 'Start again' }))
  expect(server.sent('POST', `${SAGA}/retry`)).toHaveLength(0)
  await user.click(screen.getByRole('button', { name: 'Yes, start again' }))

  expect(await screen.findByText(/Started again by First operator/)).toBeVisible()
  expect(server.sent('POST', `${SAGA}/retry`)).toHaveLength(1)
})

test.each(['WAITING', 'UNDO_WAITING', 'DONE'] as const)('a step that is %s has no restart button', async (status) => {
  server.on(`GET ${SAGA}`, sagaWith(status))
  openPage(`/operator/orders/${ORDER.id}`)

  expect(await screen.findByText('PKG-1')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Start again' })).not.toBeInTheDocument()
})

test('a live message shows the new step', async () => {
  server.on(`GET ${SAGA}`, sagaWith('NEEDS_ATTENTION'), sagaWith('UNDONE'))
  openPage(`/operator/orders/${ORDER.id}`)
  await screen.findByText('Needs attention')

  act(() => server.liveConnections[0]?.sendMessage('order-changed', { id: ORDER.id }))

  expect(await screen.findByText('Cancelled')).toBeVisible()
})

test('a dead letter that another operator has already closed shows the reason', async () => {
  server
    .on('GET /dead-letters?page=0&size=20', pageOf([LETTER], 1))
    .on(`POST /dead-letters/${LETTER.id}/resend`, problem(409, 'This message was already sent again or closed'))
  const user = openPage('/operator/dead-letters')

  await user.click(await screen.findByRole('button', { name: 'Send again' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('already sent again or closed')
})

test('a sent dead letter disappears', async () => {
  server
    .on('GET /dead-letters?page=0&size=20', pageOf([LETTER], 1), pageOf([], 0))
    .on(`POST /dead-letters/${LETTER.id}/resend`, { status: 204 })
  const user = openPage('/operator/dead-letters')

  await user.click(await screen.findByRole('button', { name: 'Send again' }))

  expect(await screen.findByText('Nothing. All is well.')).toBeVisible()
})

test('without the demo mode, the menu has no demo page', async () => {
  server.on('GET /orders?page=0&size=20', pageOf([ORDER], 1))
  openPage('/operator/orders')

  expect(await screen.findByRole('link', { name: /ORD-1001/ })).toHaveAttribute('href', `/operator/orders/${ORDER.id}`)
  expect(screen.queryByRole('link', { name: 'Demo' })).not.toBeInTheDocument()
})

test('in demo mode, a click breaks a system', async () => {
  server
    .on('GET /demo/switches', { status: 200, body: SWITCHES })
    .on('PUT /demo/switches/WMS/DOWN', { status: 200, body: { ...SWITCHES, WMS: 'DOWN' } })
  const user = openPage('/operator/demo')
  const warehouse = within(await screen.findByRole('group', { name: 'WMS' }))

  await user.click(warehouse.getByRole('radio', { name: 'Down' }))

  expect(await warehouse.findByText('It does not work at all.')).toBeVisible()
  expect(warehouse.getByRole('radio', { name: 'Down' })).toBeChecked()
  expect(screen.getByRole('link', { name: 'Demo' })).toBeVisible()
})

function stepWith(status: Step['status']): Step {
  return { step: 'WMS', status, attempts: 10, reference: 'PKG-1' }
}

function sagaWith(status: Step['status'], restarts: object[] = []) {
  const body = { orderId: ORDER.id, orderNumber: ORDER.orderNumber, steps: [stepWith(status)], restarts }
  return { status: 200, body }
}

function pageOf(items: object[], total: number) {
  return { status: 200, body: { items, page: 0, size: 20, total } }
}
