import { screen } from '@testing-library/react'
import type { UserEvent } from '@testing-library/user-event'
import { beforeEach, expect, test } from 'vitest'
import { BROKEN, FakeServer } from '../test/FakeServer'
import { CLIENT, ORDER, problem } from '../test/data'
import { openPage } from '../test/openPage'

const ACCEPTED = { status: 202, body: ORDER }

let server: FakeServer

beforeEach(() => {
  server = new FakeServer()
    .on('GET /auth/me', { status: 200, body: CLIENT })
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: ORDER })
    .on(`GET /orders/${ORDER.id}/timeline`, { status: 200, body: [{ status: 'RECEIVED', at: ORDER.createdAt }] })
})

test('the form sends the order as the contract wants it', async () => {
  server.on('POST /orders', ACCEPTED)
  const user = openPage('/orders/new')
  await fillIn(user)
  await user.click(screen.getByLabelText('This order is urgent'))
  await user.click(screen.getByRole('button', { name: 'Send order' }))

  expect(await screen.findByRole('heading', { name: 'ORD-1001' })).toBeVisible()
  expect(server.sent('POST', '/orders')[0]?.body).toEqual({
    product: 'Flower box',
    quantity: 2,
    weightGrams: 1005,
    recipientName: 'Nimal Perera',
    address: '12 Galle Road, Colombo',
    latitude: 6.9271,
    longitude: 79.8612,
    priority: 'HIGH',
  })
})

test.each([
  ['the database is down', problem(503, 'Please try again later.')],
  ['the connection breaks', BROKEN],
] as const)('when %s, the second try has the same key', async (_, failure) => {
  server.on('POST /orders', failure, ACCEPTED)
  const user = openPage('/orders/new')
  await fillIn(user)
  await user.click(screen.getByRole('button', { name: 'Send order' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('You will never get the same order twice.')
  await user.click(screen.getByRole('button', { name: 'Try again' }))

  expect(await screen.findByRole('heading', { name: 'ORD-1001' })).toBeVisible()
  const [first, second] = server.sent('POST', '/orders')
  expect(first?.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
  expect(second).toEqual(first)
})

test('the next order has a new key', async () => {
  server.on('POST /orders', ACCEPTED)
  const user = openPage('/orders/new')
  await fillIn(user)
  await user.click(screen.getByRole('button', { name: 'Send order' }))
  await screen.findByRole('heading', { name: 'ORD-1001' })

  await user.click(screen.getByRole('link', { name: 'New order' }))
  await fillIn(user)
  await user.click(screen.getByRole('button', { name: 'Send order' }))
  await screen.findByRole('heading', { name: 'ORD-1001' })

  const [first, second] = server.sent('POST', '/orders')
  expect(second?.body).toEqual(first?.body)
  expect(second?.headers['Idempotency-Key']).not.toBe(first?.headers['Idempotency-Key'])
})

test('a changed form with a used key shows the way to the first order', async () => {
  server.on('POST /orders', problem(422, 'This Idempotency-Key was used for another order.'))
  const user = openPage('/orders/new')
  await fillIn(user)
  await user.click(screen.getByRole('button', { name: 'Send order' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('was already accepted')
  expect(screen.getByRole('link', { name: 'your orders' })).toHaveAttribute('href', '/orders')
})

test('the error of a field stands next to the field', async () => {
  const errors = [{ field: 'weightGrams', message: 'must be less than or equal to 1000000' }]
  server.on('POST /orders', problem(400, 'The request is not valid.', errors))
  const user = openPage('/orders/new')
  await fillIn(user)
  await user.click(screen.getByRole('button', { name: 'Send order' }))

  await screen.findByRole('alert')
  const weight = screen.getByLabelText('Weight of the package (kg)')
  expect(weight).toBeInvalid()
  expect(weight).toHaveAccessibleDescription('must be less than or equal to 1000000')
  expect(screen.getByLabelText('Product')).toBeValid()
})

async function fillIn(user: UserEvent) {
  await user.type(await screen.findByLabelText('Product'), 'Flower box')
  await user.clear(screen.getByLabelText('Quantity'))
  await user.type(screen.getByLabelText('Quantity'), '2')
  // 1.005 * 1000 is 1004.9999999999999 in JavaScript.
  await user.type(screen.getByLabelText('Weight of the package (kg)'), '1.005')
  await user.type(screen.getByLabelText('Recipient'), 'Nimal Perera')
  await user.type(screen.getByLabelText('Address'), '12 Galle Road, Colombo')
  await user.type(screen.getByLabelText('Latitude'), '6.9271')
  await user.type(screen.getByLabelText('Longitude'), '79.8612')
}
