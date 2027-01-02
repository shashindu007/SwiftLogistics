import { expect, test, vi } from 'vitest'
import { BROKEN, FakeServer } from '../test/FakeServer'
import { problem } from '../test/data'
import { request } from './client'

test('a broken connection is an error with the status 0', async () => {
  new FakeServer().on('GET /orders', BROKEN)

  await expect(request('GET', '/orders')).rejects.toMatchObject({
    status: 0,
    message: 'The server cannot be reached.',
  })
})

test('an error page of the proxy is not shown to the user', async () => {
  vi.stubGlobal('fetch', async () => new Response('<html>Bad Gateway</html>', { status: 502 }))

  await expect(request('GET', '/orders')).rejects.toMatchObject({
    status: 502,
    message: 'The server cannot be reached.',
  })
})

test('the error has the message of each field', async () => {
  const fields = [{ field: 'quantity', message: 'must be greater than or equal to 1' }]
  new FakeServer().on('POST /orders', problem(400, 'The request is not valid.', fields))

  await expect(request('POST', '/orders', { body: {} })).rejects.toMatchObject({
    status: 400,
    message: 'The request is not valid.',
    fields: { quantity: 'must be greater than or equal to 1' },
  })
})

test('an answer without content is fine', async () => {
  new FakeServer().on('POST /auth/logout', { status: 204 })

  await expect(request('POST', '/auth/logout')).resolves.toBeUndefined()
})
