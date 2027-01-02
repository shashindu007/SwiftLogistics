import type { ReactNode } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError } from '../api/client'
import type { Timeline } from '../api/types'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { showSeconds } from '../ui/time'
import { StatusLabel } from './StatusLabel'
import { useOrder, useTimeline } from './orderApi'
import { DELIVERY_FAILURE, STATUS } from './status'

interface Props {
  /** The address of the list. */
  listPath: string
  /** More about this order, only for operators. */
  children?: ReactNode
}

export function OrderPage({ listPath, children }: Props) {
  const { id = '' } = useParams()
  const order = useOrder(id)
  const timeline = useTimeline(id)

  if (order.isPending) {
    return <Loading />
  }
  if (!order.data) {
    // 400 means: the address has no order id at all.
    const unknown = order.error instanceof ApiError && [400, 404].includes(order.error.status)
    return <ErrorBox>{unknown ? 'There is no such order.' : order.error.message}</ErrorBox>
  }

  const { data } = order
  return (
    <>
      <Link to={listPath} className="text-sm text-brand underline">
        All orders
      </Link>
      <div className="mt-3 mb-6 flex flex-wrap items-center gap-4">
        <h1 className="font-mono text-2xl font-semibold">{data.orderNumber}</h1>
        <StatusLabel status={data.status} />
      </div>
      {order.isError && <ErrorBox>{order.error.message} This page can be old.</ErrorBox>}
      {data.rejectionReason && <ErrorBox>{data.rejectionReason}</ErrorBox>}
      {children}

      <div className="mt-6 grid gap-8 md:grid-cols-2">
        <section aria-labelledby="history">
          <h2 id="history" className="mb-4 font-semibold">
            History
          </h2>
          {timeline.data && <History timeline={timeline.data} />}
          {timeline.isError && !timeline.data && <ErrorBox>{timeline.error.message}</ErrorBox>}
          {data.hasProof && <Proof orderId={id} />}
        </section>
        <section aria-labelledby="details">
          <h2 id="details" className="mb-4 font-semibold">
            Details
          </h2>
          <dl className="divide-y divide-line rounded-lg border border-line bg-white">
            <Detail name="Product">
              {data.quantity} × {data.product}
            </Detail>
            <Detail name="Weight">{data.weightGrams / 1000} kg</Detail>
            <Detail name="Recipient">{data.recipientName}</Detail>
            <Detail name="Address">{data.address}</Detail>
            <Detail name="Position">
              {data.latitude}, {data.longitude}
            </Detail>
            <Detail name="Priority">{data.priority === 'HIGH' ? 'Urgent' : 'Normal'}</Detail>
            {data.note && <Detail name="Note">{data.note}</Detail>}
          </dl>
        </section>
      </div>
    </>
  )
}

/** The browser loads the picture with the login cookie, so nobody else can open this address. */
function Proof({ orderId }: { orderId: string }) {
  const address = `/api/v1/orders/${orderId}/proof`
  return (
    <figure className="mt-6">
      <a href={address} target="_blank" rel="noreferrer">
        <img
          src={address}
          alt="Photo or signature from the delivery"
          className="max-h-80 rounded-lg border border-line bg-white"
        />
      </a>
      <figcaption className="mt-1 text-sm text-muted">From the driver, at the door</figcaption>
    </figure>
  )
}

function History({ timeline }: { timeline: Timeline }) {
  return (
    <ol className="border-l-2 border-brand">
      {timeline.map((entry) => (
        <li key={entry.status} className="relative pb-6 pl-6 last:pb-0">
          <span aria-hidden className="absolute top-1.5 -left-[7px] size-3 rounded-full bg-brand" />
          <p className="font-medium">{STATUS[entry.status].label}</p>
          <p className="text-sm text-muted">{STATUS[entry.status].meaning}</p>
          {entry.reason && <p className="text-sm font-medium text-danger">{DELIVERY_FAILURE[entry.reason]}</p>}
          <time dateTime={entry.at} className="text-sm text-muted">
            {showSeconds(entry.at)}
          </time>
        </li>
      ))}
    </ol>
  )
}

function Detail({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="grid grid-cols-[7rem_1fr] gap-4 px-4 py-3">
      <dt className="text-sm text-muted">{name}</dt>
      <dd className="break-words whitespace-pre-line">{children}</dd>
    </div>
  )
}
