import { MutationCache, QueryCache, QueryClient, useQuery } from '@tanstack/react-query'
import { ApiError, request } from '../api/client'
import type { Account, NewAccount } from '../api/types'

/** Who uses this page. Ended means: the login was valid, but its hour is over. */
export interface Session {
  account: Account | null
  ended: boolean
}

const SESSION = ['session']

/** Keeps the data of all pages in memory. */
export function createQueryClient(): QueryClient {
  const onError = (error: Error) => noticeEndedLogin(client, error)
  const client: QueryClient = new QueryClient({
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

/** A 401 on any request means that the login has ended. */
function noticeEndedLogin(client: QueryClient, error: unknown) {
  if (error instanceof ApiError && error.status === 401) {
    client.setQueryData<Session>(SESSION, (old) => (old?.account ? { ...old, ended: true } : old))
  }
}

/** Reads a form with {@link AccountFields}. */
export function readAccount(form: HTMLFormElement): NewAccount {
  const values = new FormData(form)
  return {
    name: String(values.get('name')),
    email: String(values.get('email')),
    password: String(values.get('password')),
  }
}

/** Asked only once. After that, only a login, a logout or a 401 changes the session. */
export function useSession() {
  return useQuery({
    queryKey: SESSION,
    queryFn: loadSession,
    staleTime: Infinity,
    gcTime: Infinity,
    // The server was down when the page was opened. So the page comes back by itself.
    refetchInterval: (query) => (query.state.status === 'error' ? 5_000 : false),
  })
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

/** Only finds out if the login has ended. Another error changes nothing. */
export function checkLogin(client: QueryClient) {
  request('GET', '/auth/me').catch((error) => noticeEndedLogin(client, error))
}

/** Loads everything on the screen again. Not the session, because a 401 there would forget who was logged in. */
export function reloadAll(client: QueryClient) {
  client.invalidateQueries({ predicate: (query) => query.queryKey[0] !== SESSION[0] })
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
