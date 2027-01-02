import { useMutation } from '@tanstack/react-query'
import { Button } from '../../ui/Button'
import { ErrorBox } from '../../ui/ErrorBox'
import { loadVehicle } from './routeApi'

/** Only in demo mode. In real work, a person in the warehouse loads the vehicle, and the WMS tells us. */
export function LoadVehicle({ routeId }: { routeId: string }) {
  const loading = useMutation({ mutationFn: () => loadVehicle(routeId) })

  return (
    <div className="flex flex-wrap items-center gap-3">
      <Button type="button" busy={loading.isPending} onClick={() => loading.mutate()}>
        Load the vehicle (demo)
      </Button>
      {loading.isError && <ErrorBox>{loading.error.message}</ErrorBox>}
      {loading.data?.loaded === 0 && (
        <p role="status" className="text-sm">
          No package was loaded. The vehicle already has them, or the simulated warehouse does not know them.
        </p>
      )}
    </div>
  )
}
