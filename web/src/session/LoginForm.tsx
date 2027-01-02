import { useMutation } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import type { Account } from '../api/types'
import { Button } from '../ui/Button'
import { ErrorBox } from '../ui/ErrorBox'
import { TextField } from '../ui/TextField'
import { login } from './session'

/** The login page uses it, and also {@link RequireRole} when the login has ended. */
export function LoginForm({ onLogin }: { onLogin: (account: Account) => void }) {
  const loggingIn = useMutation({
    mutationFn: (form: FormData) => login(String(form.get('email')), String(form.get('password'))),
    onSuccess: onLogin,
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    loggingIn.mutate(new FormData(event.currentTarget))
  }

  return (
    <form onSubmit={submit} className="space-y-4">
      <TextField label="Email" name="email" type="email" autoComplete="username" required />
      <TextField label="Password" name="password" type="password" autoComplete="current-password" required />
      {loggingIn.isError && <ErrorBox>{loggingIn.error.message}</ErrorBox>}
      <Button busy={loggingIn.isPending}>Log in</Button>
    </form>
  )
}
