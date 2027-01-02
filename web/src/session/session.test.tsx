import { screen, waitFor } from '@testing-library/react'
import { beforeEach, expect, test, vi } from 'vitest'
import { BROKEN, FakeServer } from '../test/FakeServer'
import { CLIENT, ORDER, OTHER_CLIENT, problem } from '../test/data'
import { openPage } from '../test/openPage'
import { leaveTo } from './session'

// The test browser cannot load a new page. So the tests only check that the website asks for it.
vi.mock('./session', async (original) => ({ ...(await original<object>()), leaveTo: vi.fn() }))

const NOT_LOGGED_IN = problem(401, 'You are not logged in.')
const ONE_ORDER = { status: 200, body: { items: [ORDER], page: 0, size: 20, total: 1 } }

let server: FakeServer

beforeEach(() => {
  server = new FakeServer()
})

test('after the login, the user sees the page that they wanted to open', async () => {
  server
    .on('GET /auth/me', NOT_LOGGED_IN)
    .on('POST /auth/login', { status: 200, body: CLIENT })
    .on('GET /orders?page=1&size=20', { status: 200, body: { items: [ORDER], page: 1, size: 20, total: 21 } })
  const user = openPage('/orders?page=2')

  await user.type(await screen.findByLabelText('Email'), CLIENT.email)
  await user.type(screen.getByLabelText('Password'), 'a-long-password')
  await user.click(screen.getByRole('button', { name: 'Log in' }))

  expect(await screen.findByText('ORD-1001')).toBeVisible()
  expect(screen.getByText('Page 2 of 2')).toBeVisible()
})

test('a wrong password shows the message of the server', async () => {
  server.on('GET /auth/me', NOT_LOGGED_IN).on('POST /auth/login', problem(401, 'Email or password is wrong.'))
  const user = openPage('/login')

  await user.type(await screen.findByLabelText('Email'), CLIENT.email)
  await user.type(screen.getByLabelText('Password'), 'wrong-password')
  await user.click(screen.getByRole('button', { name: 'Log in' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('Email or password is wrong.')
  expect(screen.getByLabelText('Email')).toHaveValue(CLIENT.email)
})

test('a new client is logged in at once', async () => {
  server
    .on('GET /auth/me', NOT_LOGGED_IN)
    .on('POST /auth/register', { status: 201, body: CLIENT })
    .on('POST /auth/login', { status: 200, body: CLIENT })
    .on('GET /orders?page=0&size=20', { status: 200, body: { items: [], page: 0, size: 20, total: 0 } })
  const user = openPage('/register')

  await user.type(await screen.findByLabelText('Name of the shop'), CLIENT.name)
  await user.type(screen.getByLabelText('Email'), CLIENT.email)
  await user.type(screen.getByLabelText('Password'), 'a-long-password')
  await user.click(screen.getByRole('button', { name: 'Create account' }))

  expect(await screen.findByText(/There are no orders yet/)).toBeVisible()
})

test('a client cannot open the page of an operator', async () => {
  server.on('GET /auth/me', { status: 200, body: CLIENT }).on('GET /orders?page=0&size=20', ONE_ORDER)
  openPage('/operator')

  expect(await screen.findByRole('heading', { name: 'Your orders' })).toBeVisible()
})

test('a page that was opened while the server is down comes back by itself', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  server.on('GET /auth/me', BROKEN).on('GET /orders?page=0&size=20', ONE_ORDER)
  openPage('/orders')
  await vi.advanceTimersByTimeAsync(4_000)
  expect(screen.getByRole('alert')).toHaveTextContent('The server cannot be reached.')

  server.on('GET /auth/me', { status: 200, body: CLIENT })
  await vi.advanceTimersByTimeAsync(6_000)

  expect(await screen.findByText('ORD-1001')).toBeVisible()
  vi.useRealTimers()
})

test('when the login ends, a half-finished order is not lost', async () => {
  server
    .on('GET /auth/me', { status: 200, body: CLIENT })
    .on('POST /orders', NOT_LOGGED_IN, { status: 202, body: ORDER })
    .on('POST /auth/login', { status: 200, body: CLIENT })
    .on(`GET /orders/${ORDER.id}`, { status: 200, body: ORDER })
    .on(`GET /orders/${ORDER.id}/timeline`, { status: 200, body: [{ status: 'RECEIVED', at: ORDER.createdAt }] })
  const user = openPage('/orders/new')
  await user.type(await screen.findByLabelText('Product'), 'Flower box')
  await user.type(screen.getByLabelText('Weight of the package (kg)'), '2.5')
  await user.type(screen.getByLabelText('Recipient'), 'Nimal Perera')
  await user.type(screen.getByLabelText('Address'), '12 Galle Road, Colombo')
  await user.type(screen.getByLabelText('Latitude'), '6.9271')
  await user.type(screen.getByLabelText('Longitude'), '79.8612')
  await user.click(screen.getByRole('button', { name: 'Send order' }))

  expect(await screen.findByRole('heading', { name: 'Your login has ended' })).toBeVisible()
  expect(screen.getByLabelText('Product')).not.toBeVisible()
  await user.type(screen.getByLabelText('Email'), CLIENT.email)
  await user.type(screen.getByLabelText('Password'), 'a-long-password')
  await user.click(screen.getByRole('button', { name: 'Log in' }))

  await waitFor(() => expect(screen.getByLabelText('Product')).toBeVisible())
  expect(screen.getByLabelText('Product')).toHaveValue('Flower box')
  await user.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByRole('heading', { name: 'ORD-1001' })).toBeVisible()
  const [first, second] = server.sent('POST', '/orders')
  expect(second).toEqual(first)
})

test('another user who logs in on an ended page starts with an empty browser memory', async () => {
  server
    .on('GET /auth/me', { status: 200, body: CLIENT })
    .on('GET /orders?page=0&size=20', NOT_LOGGED_IN)
    .on('POST /auth/login', { status: 200, body: OTHER_CLIENT })
  const user = openPage('/orders')

  await user.type(await screen.findByLabelText('Email'), OTHER_CLIENT.email)
  await user.type(screen.getByLabelText('Password'), 'a-long-password')
  await user.click(screen.getByRole('button', { name: 'Log in' }))

  await waitFor(() => expect(leaveTo).toHaveBeenCalledWith('/orders'))
  expect(screen.queryByText('Book Shop')).not.toBeInTheDocument()
})

test('a logout loads the page again, so nothing stays in the memory', async () => {
  server
    .on('GET /auth/me', { status: 200, body: CLIENT })
    .on('GET /orders?page=0&size=20', ONE_ORDER)
    .on('POST /auth/logout', { status: 204 })
  const user = openPage('/orders')

  await user.click(await screen.findByRole('button', { name: 'Log out' }))

  await waitFor(() => expect(leaveTo).toHaveBeenCalledWith('/login'))
})

test('a logout that did not work is not hidden', async () => {
  server
    .on('GET /auth/me', { status: 200, body: CLIENT })
    .on('GET /orders?page=0&size=20', ONE_ORDER)
    .on('POST /auth/logout', BROKEN)
  const user = openPage('/orders')

  await user.click(await screen.findByRole('button', { name: 'Log out' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('You are still logged in.')
  expect(leaveTo).not.toHaveBeenCalled()
})
