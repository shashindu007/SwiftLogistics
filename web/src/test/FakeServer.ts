import { vi } from 'vitest'

interface Answer {
  status: number
  body?: unknown
}

interface ReceivedRequest {
  method: string
  path: string
  headers: Record<string, string>
  body: unknown
}

/** An answer that never arrives, because the connection breaks. */
export const BROKEN = 'BROKEN'

/** Plays order-service. It remembers every request, so a test can look at them. */
export class FakeServer {
  readonly requests: ReceivedRequest[] = []
  private readonly answers = new Map<string, (Answer | typeof BROKEN)[]>()

  constructor() {
    vi.stubGlobal('fetch', (url: string, init: RequestInit) => this.answer(url, init))
  }

  /** One answer after the other. The last one stays. */
  on(request: string, ...answers: (Answer | typeof BROKEN)[]): this {
    this.answers.set(request, answers)
    return this
  }

  sent(method: string, path: string): ReceivedRequest[] {
    return this.requests.filter((request) => request.method === method && request.path === path)
  }

  private async answer(url: string, init: RequestInit): Promise<Response> {
    const method = init.method ?? 'GET'
    const path = url.replace('/api/v1', '')
    const body = typeof init.body === 'string' ? JSON.parse(init.body) : undefined
    this.requests.push({ method, path, headers: { ...(init.headers as Record<string, string>) }, body })

    const waiting = this.answers.get(`${method} ${path}`)
    const answer = waiting && waiting.length > 1 ? waiting.shift() : waiting?.[0]
    if (!answer) {
      throw new Error(`The test has no answer for ${method} ${path}`)
    }
    if (answer === BROKEN) {
      throw new TypeError('Failed to fetch')
    }
    return new Response(answer.body === undefined ? null : JSON.stringify(answer.body), { status: answer.status })
  }
}
