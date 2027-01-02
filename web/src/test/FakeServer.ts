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

/** Plays the live connection of the browser. The test decides what happens on it. */
class FakeEventSource extends EventTarget {
  static readonly CLOSED = 2
  readyState = 1
  onopen?: () => void
  onerror?: () => void

  constructor(readonly url: string) {
    super()
  }

  close() {
    this.readyState = FakeEventSource.CLOSED
  }

  sendMessage(name: string, data: unknown) {
    this.dispatchEvent(new MessageEvent(name, { data: JSON.stringify(data) }))
  }

  /** After an answer like 401 or 502, the browser gives up. */
  refuse() {
    this.close()
    this.onerror?.()
  }
}

/** Plays order-service. It remembers every request, so a test can look at them. */
export class FakeServer {
  readonly requests: ReceivedRequest[] = []
  readonly liveConnections: FakeEventSource[] = []
  private readonly answers = new Map<string, (Answer | typeof BROKEN)[]>()

  constructor() {
    vi.stubGlobal('fetch', (url: string, init: RequestInit) => this.answer(url, init))
    const { liveConnections } = this
    vi.stubGlobal(
      'EventSource',
      class extends FakeEventSource {
        constructor(url: string) {
          super(url)
          liveConnections.push(this)
        }
      },
    )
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
    // Everything else than text is a picture.
    const body = typeof init.body === 'string' ? JSON.parse(init.body) : init.body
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
