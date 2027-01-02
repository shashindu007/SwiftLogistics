import { useMutation, useQueryClient } from '@tanstack/react-query'
import type { DeadLetter } from '../api/types'
import { Button } from '../ui/Button'
import { ConfirmButton } from '../ui/ConfirmButton'
import { ErrorBox } from '../ui/ErrorBox'
import { Loading } from '../ui/Loading'
import { Pager } from '../ui/Pager'
import { usePageNumber } from '../ui/pageNumber'
import { showSeconds } from '../ui/time'
import { finishDeadLetter, useDeadLetters } from './operatorApi'

export function DeadLettersPage() {
  const letters = useDeadLetters(usePageNumber())

  return (
    <>
      <h1 className="text-2xl font-semibold">Dead letters</h1>
      <p className="mt-2 mb-6 max-w-2xl text-sm text-muted">
        Messages between our services that could not be handled. Send a message again after the reason is repaired. This is
        never dangerous, because every reader ignores what it already knows.
      </p>
      {letters.isError && <ErrorBox>{letters.error.message} The list can be old.</ErrorBox>}
      {letters.isPending && <Loading />}
      {letters.data?.total === 0 && (
        <p className="rounded-lg border border-dashed border-line p-10 text-center text-muted">Nothing. All is well.</p>
      )}
      {letters.data && letters.data.total > 0 && (
        <>
          <ul className="space-y-4">
            {letters.data.items.map((letter) => (
              <Letter key={letter.id} letter={letter} />
            ))}
          </ul>
          <Pager page={letters.data.page} size={letters.data.size} total={letters.data.total} />
        </>
      )}
    </>
  )
}

function Letter({ letter }: { letter: DeadLetter }) {
  const client = useQueryClient()
  const finishing = useMutation({
    mutationFn: (action: 'resend' | 'close') => finishDeadLetter(letter.id, action),
    onSuccess: () => client.invalidateQueries({ queryKey: ['dead-letters'] }),
  })

  return (
    <li className="rounded-lg border border-line bg-white p-4">
      <p className="font-mono text-sm font-medium break-all">{letter.queue}</p>
      <p className="mt-1 text-sm text-muted">
        {letter.reason && `${letter.reason}, `}
        {letter.times === 1 ? 'failed once' : `failed ${letter.times} times`}, first at {showSeconds(letter.arrivedAt)},{' '}
        {letter.size} bytes
      </p>
      <pre className="my-3 max-h-48 overflow-auto rounded border border-line bg-paper p-3 text-xs break-all whitespace-pre-wrap">
        {letter.content}
      </pre>
      <div className="flex flex-wrap items-center gap-3">
        <Button type="button" busy={finishing.isPending} onClick={() => finishing.mutate('resend')}>
          Send again
        </Button>
        <ConfirmButton
          label="Close"
          question="This message will not be handled any more."
          busy={finishing.isPending}
          onConfirm={() => finishing.mutate('close')}
        />
      </div>
      {finishing.isError && (
        <div className="mt-3">
          <ErrorBox>{finishing.error.message}</ErrorBox>
        </div>
      )}
    </li>
  )
}
