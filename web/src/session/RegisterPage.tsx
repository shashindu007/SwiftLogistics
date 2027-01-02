import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import { Link, Navigate } from 'react-router'
import { ApiError, request } from '../api/client'
import type { Account, NewAccount } from '../api/types'
import { Button } from '../ui/Button'
import { Card } from '../ui/Card'
import { ErrorBox } from '../ui/ErrorBox'
import { AccountFields } from './AccountFields'
import { login, readAccount, saveLogin, startPage, useSession } from './session'

export function RegisterPage() {
  const client = useQueryClient()
  const account = useSession().data?.account
  const registering = useMutation({
    mutationFn: async (newAccount: NewAccount) => {
      await request<Account>('POST', '/auth/register', { body: newAccount })
      return login(newAccount.email, newAccount.password)
    },
    onSuccess: (loggedIn) => saveLogin(client, loggedIn),
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    registering.mutate(readAccount(event.currentTarget))
  }

  if (account) {
    return <Navigate to={startPage(account.role)} replace />
  }
  const fields = registering.error instanceof ApiError ? registering.error.fields : {}
  return (
    <Card title="Create a client account">
      <form onSubmit={submit} className="space-y-4">
        <AccountFields nameLabel="Name of the shop" errors={fields} own />
        {registering.isError && <ErrorBox>{registering.error.message}</ErrorBox>}
        <Button busy={registering.isPending}>Create account</Button>
      </form>
      <p className="mt-6 text-sm text-muted">
        You have an account?{' '}
        <Link to="/login" className="font-medium text-brand underline">
          Log in
        </Link>
      </p>
    </Card>
  )
}
