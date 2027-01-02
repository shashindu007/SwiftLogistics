import { useQueryClient } from '@tanstack/react-query'
import { Navigate, Outlet, useLocation } from 'react-router'
import type { Account } from '../api/types'
import { Button } from '../ui/Button'
import { Card } from '../ui/Card'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { LoginForm } from './LoginForm'
import { leaveTo, saveLogin, startPage, useSession } from './session'

/** Shows the page only to one role. This is only for comfort: the server checks the role of every request again. */
export function RequireRole({ role }: { role: Account['role'] }) {
  const client = useQueryClient()
  const location = useLocation()
  const session = useSession()

  if (session.isPending) {
    return <Loading />
  }
  if (!session.data) {
    return (
      <Card title="Not available">
        <ErrorBox>{session.error.message}</ErrorBox>
        <Button className="mt-4" type="button" busy={session.isFetching} onClick={() => session.refetch()}>
          Try again
        </Button>
      </Card>
    )
  }

  const { account, ended } = session.data
  if (!account) {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  }
  if (account.role !== role) {
    return <Navigate to={startPage(account.role)} replace />
  }

  function continueWork(loggedIn: Account) {
    if (loggedIn.id !== account?.id) {
      leaveTo(startPage(loggedIn.role))
      return
    }
    saveLogin(client, loggedIn)
    client.invalidateQueries({ predicate: (query) => query.state.status === 'error' || query.isStale() })
  }

  // After an ended login, the page is hidden but not removed. So nobody loses the text of a half-finished form.
  return (
    <>
      {ended && (
        <Card title="Your login has ended">
          <p className="mb-4 text-sm text-muted">Log in again to continue. Your page is still here.</p>
          <LoginForm onLogin={continueWork} />
        </Card>
      )}
      <div hidden={ended}>
        <Outlet />
      </div>
    </>
  )
}
