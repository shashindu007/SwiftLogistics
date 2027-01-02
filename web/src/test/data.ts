import type { Account, Order } from '../api/types'

export const CLIENT: Account = {
  id: '01a2d546-0000-7000-8000-000000000001',
  email: 'shop@example.com',
  name: 'Flower Shop',
  role: 'CLIENT',
}

export const OTHER_CLIENT: Account = {
  id: '01a2d546-0000-7000-8000-000000000002',
  email: 'books@example.com',
  name: 'Book Shop',
  role: 'CLIENT',
}

export const OPERATOR: Account = {
  id: '01a2d546-0000-7000-8000-000000000003',
  email: 'operator@example.com',
  name: 'First operator',
  role: 'OPERATOR',
}

export const ORDER: Order = {
  id: '01a2d546-0000-7000-8000-00000000000a',
  orderNumber: 'ORD-1001',
  status: 'RECEIVED',
  hasProof: false,
  priority: 'NORMAL',
  product: 'Flower box',
  quantity: 2,
  weightGrams: 2500,
  recipientName: 'Nimal Perera',
  address: '12 Galle Road, Colombo',
  latitude: 6.9271,
  longitude: 79.8612,
  createdAt: '2027-01-02T05:00:00Z',
}

/** An error as order-service sends it. */
export function problem(status: number, detail: string, errors?: { field: string; message: string }[]) {
  return { status, body: { title: 'Error', status, detail, errors } }
}
