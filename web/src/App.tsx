import { Navigate, Route, Routes } from 'react-router'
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
          <Route path="/orders" element={<OrdersPage />} />
          <Route path="/orders/new" element={<NewOrderPage />} />
          <Route path="/orders/:id" element={<OrderPage />} />
        </Route>
      </Route>

      <Route element={<RequireRole role="OPERATOR" />}>
        <Route element={<Layout menu={[]} />}>
          <Route path="/operator" element={<p>There is nothing here yet.</p>} />
        </Route>
      </Route>

      <Route element={<RequireRole role="DRIVER" />}>
        <Route element={<Layout menu={[]} />}>
          <Route path="/driver" element={<p>There is nothing here yet.</p>} />
        </Route>
      </Route>

      {/* The login page sends a logged-in user to the right start page. */}
      <Route path="*" element={<Navigate to="/login" replace />} />
    </Routes>
  )
}
