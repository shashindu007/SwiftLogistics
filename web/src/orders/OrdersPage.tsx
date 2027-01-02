import { Link } from 'react-router'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { Pager } from '../ui/Pager'
import { usePageNumber } from '../ui/pageNumber'
import { showMinutes } from '../ui/time'
import { StatusLabel } from './StatusLabel'
import { useOrders } from './orderApi'

export function OrdersPage() {
  const page = usePageNumber()
  const orders = useOrders(page)

  return (
    <>
      <div className="mb-6 flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-2xl font-semibold">Your orders</h1>
        <Link
          to="/orders/new"
          className="inline-flex min-h-11 items-center rounded-md bg-brand px-5 font-medium text-white hover:bg-brand-dark"
        >
          New order
        </Link>
      </div>

      {orders.isError && <ErrorBox>{orders.error.message} The list can be old.</ErrorBox>}
      {orders.isPending && <Loading />}
      {orders.data?.total === 0 && (
        <p className="rounded-lg border border-dashed border-line p-10 text-center text-muted">
          You have no orders yet. Send your first one.
        </p>
      )}
      {orders.data && orders.data.total > 0 && (
        <>
          <ul className="mt-2 divide-y divide-line rounded-lg border border-line bg-white">
            {orders.data.items.map((order) => (
              <li key={order.id}>
                <Link
                  to={`/orders/${order.id}`}
                  className="grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-1 px-4 py-3 hover:bg-paper sm:grid-cols-[7rem_1fr_1fr_9rem_8rem]"
                >
                  <span className="font-mono text-sm font-medium">{order.orderNumber}</span>
                  <span className="order-3 truncate sm:order-none">{order.product}</span>
                  <span className="order-4 truncate text-sm text-muted sm:order-none">{order.recipientName}</span>
                  <span className="order-5 text-sm text-muted sm:order-none">{showMinutes(order.createdAt)}</span>
                  <span className="order-2 text-right sm:order-none">
                    <StatusLabel status={order.status} />
                  </span>
                </Link>
              </li>
            ))}
          </ul>
          <Pager page={page} size={orders.data.size} total={orders.data.total} />
        </>
      )}
    </>
  )
}
