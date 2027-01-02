import type { components } from './schema'

/** Every failed request. The status 0 means: there was no answer at all. */
export class ApiError extends Error {
  readonly status: number
  /** The message for each wrong field, for example { quantity: "must be greater than 0" }. */
  readonly fields: Record<string, string>

  constructor(status: number, message: string, fields: Record<string, string> = {}) {
    super(message)
    this.status = status
    this.fields = fields
  }
}

interface Options {
  /** A Blob is sent as it is, for example a picture. Everything else becomes JSON. */
  body?: unknown
  headers?: Record<string, string>
  /** In milliseconds. Without it, the browser decides how long it waits. */
  timeout?: number
}

/** All requests to order-service go through this function. The browser adds the login cookie by itself. */
export async function request<T>(method: string, path: string, { body, headers, timeout }: Options = {}): Promise<T> {
  const isJson = body !== undefined && !(body instanceof Blob)
  let response: Response
  let text: string
  try {
    response = await fetch('/api/v1' + path, {
      method,
      headers: isJson ? { ...headers, 'Content-Type': 'application/json' } : headers,
      body: isJson ? JSON.stringify(body) : (body as Blob | undefined),
      signal: timeout === undefined ? undefined : AbortSignal.timeout(timeout),
    })
    // Inside the try, because the connection can also break in the middle of the answer.
    text = await response.text()
  } catch {
    throw new ApiError(0, 'The server cannot be reached.')
  }
  if (!response.ok) {
    throw toError(response.status, text)
  }
  // Some answers have no content, for example 204.
  return (text === '' ? undefined : JSON.parse(text)) as T
}

function toError(status: number, text: string): ApiError {
  let problem: components['schemas']['Problem']
  try {
    problem = JSON.parse(text)
  } catch {
    // Not from order-service, for example from the proxy in front of it.
    return new ApiError(status, 'The server cannot be reached.')
  }
  const fields: Record<string, string> = {}
  for (const { field, message } of problem.errors ?? []) {
    if (field && message) {
      fields[field] = message
    }
  }
  return new ApiError(status, problem.detail ?? 'Something went wrong.', fields)
}
