import { useQuery } from '@tanstack/react-query'
import { ApiError, request } from '../api/client'
import type { DeadLetterPage, FailureMode, LegacySystem, Saga, StepProblemPage, Switches } from '../api/types'

const PAGE_SIZE = 20
/** Only for the case that a live message is lost. */
const ASK_AGAIN = 60_000

/** Without "onlyAttention", the list also has the steps that are tried again by themselves. */
export function useStepProblems(onlyAttention: boolean, page: number) {
  const filter = onlyAttention ? '&status=NEEDS_ATTENTION' : ''
  return useQuery({
    queryKey: ['sagas', 'list', onlyAttention, page],
    queryFn: () => request<StepProblemPage>('GET', `/sagas?page=${page}&size=${PAGE_SIZE}${filter}`),
    refetchInterval: ASK_AGAIN,
  })
}

export function useSaga(orderId: string) {
  return useQuery({
    queryKey: ['sagas', orderId],
    queryFn: () => request<Saga>('GET', `/sagas/${orderId}`),
    refetchInterval: ASK_AGAIN,
  })
}

export function restartSaga(orderId: string) {
  return request('POST', `/sagas/${orderId}/retry`)
}

export function useDeadLetters(page: number) {
  return useQuery({
    queryKey: ['dead-letters', page],
    queryFn: () => request<DeadLetterPage>('GET', `/dead-letters?page=${page}&size=${PAGE_SIZE}`),
    refetchInterval: ASK_AGAIN,
  })
}

export function finishDeadLetter(id: string, action: 'resend' | 'close') {
  return request('POST', `/dead-letters/${id}/${action}`)
}

export const SWITCHES = ['switches']

export function useSwitches() {
  return useQuery({
    queryKey: SWITCHES,
    queryFn: () => request<Switches>('GET', '/demo/switches'),
  })
}

export function setSwitch(system: LegacySystem, mode: FailureMode) {
  return request<Switches>('PUT', `/demo/switches/${system}/${mode}`)
}

/** Without the demo mode, the server does not know the address. Every other error means that it is there. */
export function useIsDemo(): boolean {
  const switches = useSwitches()
  return switches.isSuccess || (switches.error instanceof ApiError && switches.error.status !== 404)
}
