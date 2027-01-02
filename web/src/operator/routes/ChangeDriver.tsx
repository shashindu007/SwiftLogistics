import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import { Button } from '../../ui/Button'
import { ErrorBox } from '../../ui/ErrorBox'
import { SelectField } from '../../ui/TextField'
import { changeDriver, useDrivers } from './routeApi'

interface Props {
  routeId: string
  busyDrivers: Set<string>
}

/** Only before the first stop is finished. */
export function ChangeDriver({ routeId, busyDrivers }: Props) {
  const client = useQueryClient()
  const free = useDrivers().data?.filter((driver) => !busyDrivers.has(driver.id)) ?? []
  const changing = useMutation({
    mutationFn: (driverId: string) => changeDriver(routeId, driverId),
    onSuccess: () => client.invalidateQueries({ queryKey: ['routes'] }),
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    changing.mutate(String(new FormData(event.currentTarget).get('driver')))
  }

  if (free.length === 0) {
    return null
  }
  return (
    <form onSubmit={submit} className="flex flex-wrap items-end gap-3">
      <SelectField label="Another driver" name="driver">
        {free.map((driver) => (
          <option key={driver.id} value={driver.id}>
            {driver.name}
          </option>
        ))}
      </SelectField>
      <Button busy={changing.isPending}>Change driver</Button>
      {changing.isError && <ErrorBox>{changing.error.message}</ErrorBox>}
    </form>
  )
}
