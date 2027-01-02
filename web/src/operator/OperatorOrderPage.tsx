import { useParams } from 'react-router'
import { OrderPage } from '../orders/OrderPage'
import { SagaSteps } from './SagaSteps'

/** The same page as for the client, and the technical steps. */
export function OperatorOrderPage() {
  const { id = '' } = useParams()
  return (
    <OrderPage listPath="/operator/orders">
      <SagaSteps orderId={id} />
    </OrderPage>
  )
}
