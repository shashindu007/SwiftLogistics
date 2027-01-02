import { MutationCache, QueryCache, QueryClient, useQuery } from '@tanstack/react-query'
import { ApiError, request } from '../api/client'
import type { Account } from '../api/types'

/** Who uses this page. Ended means: the login was valid, but its hour is over. */
export interface Session {
  account: Account | null
  ended: boolean
}

const SESSION = ['session']

/** Keeps the data of all pages in memory. A 401 on any request means that the login has ended. */
export function createQueryClient(): QueryClient {
  const onError = (error: Error) => {
    if (error instanceof ApiError && error.status === 401) {
      client.setQueryData<Session>(SESSION, (old) => (old?.account ? { ...old, ended: true } : old))
    }
  }
  const client = new QueryClient({
    queryCache: new QueryCache({ onError }),
    mutationCache: new MutationCache({ onError }),
    defaultOptions: {
      queries: {
        // Asking again helps when the server is down, but not after a clear "no" like 404.
        retry: (failures, error) => failures < 2 && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
      },
    },
  })
  return client
}

/** Asked only once. After that, only a login, a logout or a 401 changes the session. */
export function useSession() {
  return useQuery({ queryKey: SESSION, queryFn: loadSession, staleTime: Infinity, gcTime: Infinity })
}

async function loadSession(): Promise<Session> {
  try {
    return { account: await request<Account>('GET', '/auth/me'), ended: false }
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return { account: null, ended: false }
    }
    throw error
  }
}

export function saveLogin(client: QueryClient, account: Account) {
  client.setQueryData<Session>(SESSION, { account, ended: false })
}

export function login(email: string, password: string): Promise<Account> {
  return request<Account>('POST', '/auth/login', { body: { email, password } })
}

export function startPage(role: Account['role']): string {
  return { CLIENT: '/orders', DRIVER: '/driver', OPERATOR: '/operator' }[role]
}

/** Loads the whole page again. So nothing of the last user stays in the memory of the browser. */
export function leaveTo(path: string) {
  window.location.assign(path)
}
