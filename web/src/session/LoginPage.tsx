import { useQueryClient } from '@tanstack/react-query'
import { Link, Navigate, useLocation } from 'react-router'
import { Card } from '../ui/Card'
import { LoginForm } from './LoginForm'
import { saveLogin, startPage, useSession } from './session'

export function LoginPage() {
  const client = useQueryClient()
  const account = useSession().data?.account
  // The page that the user wanted to open before the login.
  const from: string | undefined = useLocation().state?.from

  if (account) {
    return <Navigate to={from ?? startPage(account.role)} replace />
  }
  return (
    <Card title="Log in">
      <LoginForm onLogin={(loggedIn) => saveLogin(client, loggedIn)} />
      <p className="mt-6 text-sm text-muted">
        New here?{' '}
        <Link to="/register" className="font-medium text-brand underline">
          Create a client account
        </Link>
      </p>
    </Card>
  )
}
