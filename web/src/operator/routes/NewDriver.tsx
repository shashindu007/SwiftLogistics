import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import { ApiError } from '../../api/client'
import { AccountFields } from '../../session/AccountFields'
import { readAccount } from '../../session/session'
import { Button } from '../../ui/Button'
import { ErrorBox } from '../../ui/ErrorBox'
import { DRIVERS, createDriver } from './routeApi'

export function NewDriver() {
  const client = useQueryClient()
  const creating = useMutation({
    mutationFn: createDriver,
    onSuccess: () => client.invalidateQueries({ queryKey: DRIVERS }),
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    creating.mutate(readAccount(form), { onSuccess: () => form.reset() })
  }

  return (
    <details className="mt-6 border-t border-line pt-4">
      <summary className="cursor-pointer text-sm font-medium text-brand">New driver</summary>
      <form onSubmit={submit} className="mt-4 space-y-4">
        <AccountFields nameLabel="Name" own={false} errors={creating.error instanceof ApiError ? creating.error.fields : {}} />
        {creating.isError && <ErrorBox>{creating.error.message}</ErrorBox>}
        {creating.data && (
          <p role="status" className="text-sm text-brand">
            {creating.data.name} can log in now.
          </p>
        )}
        <Button busy={creating.isPending}>Create driver</Button>
      </form>
    </details>
  )
}
