import { screen, within } from '@testing-library/react'
import { beforeEach, expect, test } from 'vitest'
import { FakeServer } from '../test/FakeServer'
import { CLIENT, ORDER, problem } from '../test/data'
import { openPage } from '../test/openPage'

let server: FakeServer

beforeEach(() => {
  server = new FakeServer().on('GET /auth/me', { status: 200, body: CLIENT })
})

test('the page shows every step and the reason of a rejected order', async () => {
  const reason = 'The address is outside of Sri Lanka.'
  server
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: { ...ORDER, status: 'REJECTED', rejectionReason: reason } })
    .on(`GET /orders/${ORDER.id}/timeline`, {
      status: 200,
      body: [
        { status: 'RECEIVED', at: '2027-01-02T05:00:00Z' },
        { status: 'PROCESSING', at: '2027-01-02T05:00:01Z' },
        { status: 'REJECTED', at: '2027-01-02T05:00:04Z' },
      ],
    })
  openPage(`/orders/${ORDER.id}`)

  expect(await screen.findByText(reason)).toBeVisible()
  const history = screen.getByRole('region', { name: 'History' })
  const steps = await within(history).findAllByRole('listitem')
  expect(steps.map((step) => step.querySelector('p')?.textContent)).toEqual(['Received', 'Processing', 'Rejected'])
  expect(screen.getByText('2.5 kg')).toBeVisible()
})

test('the client sees why an order was not delivered', async () => {
  server
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: { ...ORDER, status: 'DELIVERY_FAILED' } })
    .on(`GET /orders/${ORDER.id}/timeline`, {
      status: 200,
      body: [
        { status: 'RECEIVED', at: ORDER.createdAt },
        { status: 'DELIVERY_FAILED', at: '2027-01-02T09:00:00Z', reason: 'RECIPIENT_NOT_AVAILABLE' },
      ],
    })
  openPage(`/orders/${ORDER.id}`)

  expect(await screen.findByText('Nobody was there')).toBeVisible()
})

test('the client sees the photo of the driver', async () => {
  server
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: { ...ORDER, status: 'DELIVERED', hasProof: true } })
    .on(`GET /orders/${ORDER.id}/timeline`, { status: 200, body: [] })
  openPage(`/orders/${ORDER.id}`)

  const photo = await screen.findByRole('img', { name: 'Photo or signature from the delivery' })
  expect(photo).toHaveAttribute('src', `/api/v1/orders/${ORDER.id}/proof`)
})

test('an unknown order has a clear message', async () => {
  server
    .on(`GET /orders/${ORDER.id}`, problem(404, 'Not found'))
    .on(`GET /orders/${ORDER.id}/timeline`, problem(404, 'Not found'))
  openPage(`/orders/${ORDER.id}`)

  expect(await screen.findByRole('alert')).toHaveTextContent('There is no such order.')
})

test('text of a client is never read as HTML', async () => {
  const attack = '<img src=x onerror=alert(1)>'
  server
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: { ...ORDER, product: attack } })
    .on(`GET /orders/${ORDER.id}/timeline`, { status: 200, body: [] })
  openPage(`/orders/${ORDER.id}`)

  expect(await screen.findByText(`2 × ${attack}`)).toBeVisible()
})
