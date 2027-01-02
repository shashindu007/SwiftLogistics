import { act, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, test, vi } from 'vitest'
import type { Account, DriverRoute, DriverStop } from '../api/types'
import { BROKEN, FakeServer } from '../test/FakeServer'
import { problem } from '../test/data'
import { openPage } from '../test/openPage'
import { describeChange } from './routeChanges'

// The test browser cannot draw. The real functions are tried in a real browser.
vi.mock('./picture', () => ({
  makeSmaller: async (photo: Blob) => photo,
  toPicture: async () => new Blob(['signature'], { type: 'image/png' }),
}))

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
const PROOF = `/driver/stops/${KANDY.orderId}/proof`
const NO_PICTURE: DriverStop = { ...KANDY, hasProof: false }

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

test('first a photo, then the delivery', async () => {
  const photo = new File(['photo'], 'photo.jpg', { type: 'image/jpeg' })
  server.on('GET /driver/route', answer(NO_PICTURE, GALLE)).on(`PUT ${PROOF}`, { status: 204 })
  const user = openPage('/driver')

  const camera = await screen.findByLabelText('Take a photo')
  expect(screen.queryByRole('button', { name: 'Delivered' })).not.toBeInTheDocument()
  await user.upload(camera, photo)

  expect(await screen.findByRole('button', { name: 'Delivered' })).toBeVisible()
  expect(screen.getByText('The picture is saved.')).toBeVisible()
  const [request] = server.sent('PUT', PROOF)
  expect(request?.body).toBe(photo)
  expect(request?.headers, 'the browser writes the type of the picture').toEqual({})
})

test('a picture that did not arrive can be sent again', async () => {
  server.on('GET /driver/route', answer(NO_PICTURE)).on(`PUT ${PROOF}`, BROKEN, { status: 204 })
  const user = openPage('/driver')
  await user.upload(await screen.findByLabelText('Take a photo'), new File(['photo'], 'photo.jpg', { type: 'image/jpeg' }))

  expect(await screen.findByText('The picture is not saved.')).toBeVisible()
  await user.click(screen.getByRole('button', { name: 'Try again' }))

  expect(await screen.findByRole('button', { name: 'Delivered' })).toBeVisible()
  expect(screen.queryByText('The picture is not saved.')).not.toBeInTheDocument()
  expect(server.sent('PUT', PROOF)).toHaveLength(2)
})

test('a picture that the server refuses is not sent again', async () => {
  server.on('GET /driver/route', answer(NO_PICTURE)).on(`PUT ${PROOF}`, problem(413, 'The picture has more than 500 KB'))
  const user = openPage('/driver')
  await user.upload(await screen.findByLabelText('Take a photo'), new File(['photo'], 'photo.jpg', { type: 'image/jpeg' }))

  expect(await screen.findByText('The picture has more than 500 KB')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Deliver without a picture' })).toBeVisible()
})

test('the recipient can sign', async () => {
  const pen = { beginPath: vi.fn(), moveTo: vi.fn(), lineTo: vi.fn(), stroke: vi.fn(), fillRect: vi.fn() }
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(pen as never)
  HTMLCanvasElement.prototype.setPointerCapture = vi.fn()
  server.on('GET /driver/route', answer(NO_PICTURE)).on(`PUT ${PROOF}`, { status: 204 })
  const user = openPage('/driver')

  await user.click(await screen.findByRole('button', { name: 'Signature' }))
  const field = screen.getByLabelText('Field for the signature')
  expect(screen.getByRole('button', { name: 'Save the signature' }), 'an empty field').toBeDisabled()
  await user.pointer([{ keys: '[MouseLeft>]', target: field }, { target: field, coords: { x: 9, y: 9 } }, '[/MouseLeft]'])
  expect(pen.stroke).toHaveBeenCalled()
  await user.click(screen.getByRole('button', { name: 'Save the signature' }))

  expect(await screen.findByRole('button', { name: 'Delivered' })).toBeVisible()
  expect((server.sent('PUT', PROOF)[0]?.body as Blob).type).toBe('image/png')
})

test('a broken camera does not stop the driver', async () => {
  server.on('GET /driver/route', answer(NO_PICTURE, GALLE)).on(`POST ${RESULT}`, answer(KANDY_DONE, GALLE))
  const user = openPage('/driver')

  await user.click(await screen.findByRole('button', { name: 'Deliver without a picture' }))
  await user.click(screen.getByRole('button', { name: 'Yes, deliver without a picture' }))

  expect(await screen.findByText(/1 of 2 stops finished/)).toBeVisible()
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
    hasProof: true,
  }
}

function route(...stops: DriverStop[]): DriverRoute {
  return { day: '2027-01-02', stops }
}

function answer(...stops: DriverStop[]) {
  return { status: 200, body: route(...stops) }
}
