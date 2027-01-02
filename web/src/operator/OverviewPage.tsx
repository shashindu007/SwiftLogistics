import { Link, useSearchParams } from 'react-router'
import type { StepProblemPage } from '../api/types'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { Pager } from '../ui/Pager'
import { usePageNumber } from '../ui/pageNumber'
import { showMinutes } from '../ui/time'
import { StepLabel } from './StepLabel'
import { useDeadLetters, useStepProblems } from './operatorApi'

/** The start page of an operator: is there something to do? */
export function OverviewPage() {
  const [search] = useSearchParams()
  const onlyAttention = search.get('show') === 'attention'
  const problems = useStepProblems(onlyAttention, usePageNumber())

  const all = useStepProblems(false, 0).data?.total
  const attention = useStepProblems(true, 0).data?.total
  const waiting = all !== undefined && attention !== undefined ? all - attention : undefined
  const deadLetters = useDeadLetters(0).data?.total

  return (
    <>
      <h1 className="mb-6 text-2xl font-semibold">Overview</h1>
      <div className="grid gap-4 sm:grid-cols-3">
        <Tile to="/operator?show=attention" count={attention} label="need attention" hint="You must start them again" urgent />
        <Tile to="/operator" count={waiting} label="wait for a system" hint="Tried again by itself" />
        <Tile to="/operator/dead-letters" count={deadLetters} label="dead letters" hint="Messages that failed" urgent />
      </div>

      <h2 className="mt-10 mb-4 font-semibold">{onlyAttention ? 'Orders that need attention' : 'All orders with a problem'}</h2>
      {problems.isError && <ErrorBox>{problems.error.message} The list can be old.</ErrorBox>}
      {problems.isPending && <Loading />}
      {problems.data && <Problems page={problems.data} filter={onlyAttention ? '&show=attention' : ''} />}
    </>
  )
}

interface TileProps {
  to: string
  count: number | undefined
  label: string
  hint: string
  /** A number above 0 is red, because a person must do something. */
  urgent?: boolean
}

function Tile({ to, count, label, hint, urgent }: TileProps) {
  const red = urgent && count !== undefined && count > 0
  return (
    <Link
      to={to}
      className={`rounded-lg border bg-white p-5 hover:border-brand ${red ? 'border-danger text-danger' : 'border-line'}`}
    >
      <span className="block text-3xl font-semibold tabular-nums">{count ?? '–'}</span>
      <span className="block font-medium">{label}</span>
      <span className="block text-sm text-muted">{hint}</span>
    </Link>
  )
}

function Problems({ page, filter }: { page: StepProblemPage; filter: string }) {
  if (page.total === 0) {
    return (
      <p className="rounded-lg border border-dashed border-line p-10 text-center text-muted">Nothing. All is well.</p>
    )
  }
  return (
    <>
      <ul className="divide-y divide-line rounded-lg border border-line bg-white">
        {page.items.map((problem) => (
          <li key={problem.orderId + problem.step}>
            <Link
              to={`/operator/orders/${problem.orderId}`}
              className="flex flex-wrap items-center gap-x-5 gap-y-1 px-4 py-3 hover:bg-paper"
            >
              <span className="font-mono text-sm font-medium">{problem.orderNumber}</span>
              <span className="font-medium">{problem.step}</span>
              <StepLabel status={problem.status} />
              <span className="text-sm text-muted">{problem.error}</span>
              {problem.problemSince && (
                <span className="text-sm text-muted sm:ml-auto">since {showMinutes(problem.problemSince)}</span>
              )}
            </Link>
          </li>
        ))}
      </ul>
      <Pager page={page.page} size={page.size} total={page.total} more={filter} />
    </>
  )
}
