import { Layout, type MenuItem } from '../ui/Layout'
import { useIsDemo } from './operatorApi'

const MENU: MenuItem[] = [
  { to: '/operator', label: 'Overview' },
  { to: '/operator/orders', label: 'Orders' },
  { to: '/operator/routes', label: 'Routes' },
  { to: '/operator/dead-letters', label: 'Dead letters' },
]

export function OperatorLayout() {
  return <Layout menu={useIsDemo() ? [...MENU, { to: '/operator/demo', label: 'Demo' }] : MENU} />
}
