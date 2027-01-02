import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import { Link, Navigate } from 'react-router'
import { ApiError, request } from '../api/client'
import type { Account, NewAccount } from '../api/types'
import { Button } from '../ui/Button'
import { Card } from '../ui/Card'
import { ErrorBox } from '../ui/ErrorBox'
import { TextField } from '../ui/TextField'
import { login, saveLogin, startPage, useSession } from './session'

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
    const form = new FormData(event.currentTarget)
    registering.mutate({
      name: String(form.get('name')),
      email: String(form.get('email')),
      password: String(form.get('password')),
    })
  }

  if (account) {
    return <Navigate to={startPage(account.role)} replace />
  }
  const fields = registering.error instanceof ApiError ? registering.error.fields : {}
  return (
    <Card title="Create a client account">
      <form onSubmit={submit} className="space-y-4">
        <TextField label="Name of the shop" name="name" autoComplete="organization" maxLength={100} required
          error={fields.name} />
        <TextField label="Email" name="email" type="email" autoComplete="username" maxLength={254} required
          error={fields.email} />
        <TextField label="Password" name="password" type="password" autoComplete="new-password" minLength={10} required
          hint="At least 10 characters" error={fields.password} />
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
