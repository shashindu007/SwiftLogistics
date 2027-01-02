import { type QueryClient, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { checkLogin, reloadAll } from '../session/session'

const CONNECT_AGAIN_AFTER = 5_000
/** The server sends a sign of life every 15 seconds. */
const LONGEST_SILENCE = 40_000
const PAUSE_BETWEEN_LOADS = 1_000

/** One open connection for the whole website. The server tells us what has changed, and we load it again. */
export function useLiveUpdates(active: boolean) {
  const client = useQueryClient()

  useEffect(() => {
    if (!active) {
      return
    }
    const changedOrders = new ChangedOrders(client)
    let connection: EventSource | undefined
    let timer: number | undefined

    function connect() {
      connection?.close()
      connection = new EventSource('/api/v1/stream')
      // Messages were perhaps lost before this connection. So everything is loaded again.
      connection.onopen = () => reloadAll(client)
      connection.onerror = afterAnError
      connection.addEventListener('alive', stillConnected)
      connection.addEventListener('order-changed', (event) => {
        stillConnected()
        changedOrders.add(JSON.parse(event.data).id)
      })
      stillConnected()
    }

    function connectAfter(milliseconds: number) {
      window.clearTimeout(timer)
      timer = window.setTimeout(connect, milliseconds)
    }

    /** A broken connection is not always visible, for example after a phone has lost its network. Then it is only silent. */
    function stillConnected() {
      connectAfter(LONGEST_SILENCE)
    }

    function afterAnError() {
      // After a broken network, the browser connects again by itself. But after an answer like 401 or 502, it gives up.
      if (connection?.readyState === EventSource.CLOSED) {
        checkLogin(client)
        connectAfter(CONNECT_AGAIN_AFTER)
      }
    }

    connect()
    return () => {
      window.clearTimeout(timer)
      connection?.close()
    }
  }, [active, client])
}

/**
 * Loads changed orders again. Always one load after the other, with a pause between them.
 * On a busy day, an operator gets hundreds of messages every second.
 */
class ChangedOrders {
  private readonly ids = new Set<string>()
  private loading = false

  constructor(private readonly client: QueryClient) {}

  async add(id: string) {
    this.ids.add(id)
    if (this.loading) {
      return
    }
    this.loading = true
    while (this.ids.size > 0) {
      const now = [...this.ids]
      this.ids.clear()
      // Only the data that is on the screen is really loaded.
      await Promise.all([
        this.client.invalidateQueries({ queryKey: ['orders', 'list'] }),
        ...now.map((changed) => this.client.invalidateQueries({ queryKey: ['orders', changed] })),
      ])
      await new Promise((resolve) => setTimeout(resolve, PAUSE_BETWEEN_LOADS))
    }
    this.loading = false
  }
}
