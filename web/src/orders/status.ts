import type { DeliveryFailure, OrderStatus } from '../api/types'

interface StatusText {
  label: string
  meaning: string
  color: string
}

/** One text for each status of the contract. A new status there does not compile until it has a text here. */
export const STATUS: Record<OrderStatus, StatusText> = {
  RECEIVED: {
    label: 'Received',
    meaning: 'We have saved your order.',
    color: 'border-line bg-white text-ink',
  },
  PROCESSING: {
    label: 'Processing',
    meaning: 'We are registering it in our systems.',
    color: 'border-signal bg-signal/20 text-ink',
  },
  CONFIRMED: {
    label: 'Confirmed',
    meaning: 'All our systems have your order.',
    color: 'border-brand/40 bg-brand/10 text-brand',
  },
  READY: {
    label: 'Ready',
    meaning: 'The warehouse has packed it.',
    color: 'border-brand bg-brand/15 text-brand',
  },
  OUT_FOR_DELIVERY: {
    label: 'Out for delivery',
    meaning: 'It is on the vehicle.',
    color: 'border-brand bg-brand text-white',
  },
  DELIVERED: {
    label: 'Delivered',
    meaning: 'The recipient has it.',
    color: 'border-ink bg-ink text-white',
  },
  DELIVERY_FAILED: {
    label: 'Not delivered',
    meaning: 'The driver was there, but could not deliver it.',
    color: 'border-danger bg-danger/10 text-danger',
  },
  REJECTED: {
    label: 'Rejected',
    meaning: 'We cannot deliver this order. It is cancelled.',
    color: 'border-danger/40 bg-danger/10 text-danger',
  },
}

/** The driver chooses one of them, and the client and the operator see it. */
export const DELIVERY_FAILURE: Record<DeliveryFailure, string> = {
  RECIPIENT_NOT_AVAILABLE: 'Nobody was there',
  WRONG_ADDRESS: 'The address is wrong',
  REFUSED_BY_RECIPIENT: 'The recipient did not want it',
  DAMAGED: 'The package is damaged',
  OTHER: 'Another reason',
}
