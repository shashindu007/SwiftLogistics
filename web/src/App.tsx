import { Link, Navigate, Route, Routes } from 'react-router'
import { DriverPage } from './driver/DriverPage'
import { DeadLettersPage } from './operator/DeadLettersPage'
import { DemoPage } from './operator/DemoPage'
import { OperatorLayout } from './operator/OperatorLayout'
import { OperatorOrderPage } from './operator/OperatorOrderPage'
import { OverviewPage } from './operator/OverviewPage'
import { RoutesPage } from './operator/routes/RoutesPage'
import { NewOrderPage } from './orders/NewOrderPage'
import { OrderPage } from './orders/OrderPage'
import { OrdersPage } from './orders/OrdersPage'
import { LoginPage } from './session/LoginPage'
import { RegisterPage } from './session/RegisterPage'
import { RequireRole } from './session/RequireRole'
import { Layout, type MenuItem } from './ui/Layout'

const CLIENT_MENU: MenuItem[] = [
  { to: '/orders', label: 'Orders' },
  { to: '/orders/new', label: 'New order' },
]

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />

      <Route element={<RequireRole role="CLIENT" />}>
        <Route element={<Layout menu={CLIENT_MENU} />}>
          <Route path="/orders" element={<ClientOrdersPage />} />
          <Route path="/orders/new" element={<NewOrderPage />} />
          <Route path="/orders/:id" element={<OrderPage listPath="/orders" />} />
        </Route>
      </Route>

      <Route element={<RequireRole role="OPERATOR" />}>
        <Route element={<OperatorLayout />}>
          <Route path="/operator" element={<OverviewPage />} />
          <Route path="/operator/orders" element={<OrdersPage title="All orders" path="/operator/orders" />} />
          <Route path="/operator/orders/:id" element={<OperatorOrderPage />} />
          <Route path="/operator/routes" element={<RoutesPage />} />
          <Route path="/operator/dead-letters" element={<DeadLettersPage />} />
          <Route path="/operator/demo" element={<DemoPage />} />
        </Route>
      </Route>

      <Route element={<RequireRole role="DRIVER" />}>
        <Route element={<Layout menu={[]} />}>
          <Route path="/driver" element={<DriverPage />} />
        </Route>
      </Route>

      {/* The login page sends a logged-in user to the right start page. */}
      <Route path="*" element={<Navigate to="/login" replace />} />
    </Routes>
  )
}

function ClientOrdersPage() {
  return (
    <OrdersPage title="Your orders" path="/orders">
      <Link
        to="/orders/new"
        className="inline-flex min-h-11 items-center rounded-md bg-brand px-5 font-medium text-white hover:bg-brand-dark"
      >
        New order
      </Link>
    </OrdersPage>
  )
}
