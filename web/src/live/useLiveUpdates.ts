import { type QueryClient, type QueryKey, useQueryClient } from '@tanstack/react-query'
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
    const loader = new Loader(client)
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
        const { id } = JSON.parse(event.data)
        // A packed order waits for a route, and a driver sees when a package is on the vehicle.
        loader.loadAgain(['orders', 'list'], ['orders', id], ['sagas', 'list'], ['sagas', id], ['routes'], ['driver'])
      })
      connection.addEventListener('route-changed', () => {
        stillConnected()
        loader.loadAgain(['routes'], ['driver'])
      })
      connection.addEventListener('dead-letters-changed', () => {
        stillConnected()
        loader.loadAgain(['dead-letters'])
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
 * Loads changed data again. Always one load after the other, with a pause between them.
 * On a busy day, an operator gets hundreds of messages every second.
 */
class Loader {
  /** The text of the key is the key of the map, so the same data waits only once. */
  private readonly waiting = new Map<string, QueryKey>()
  private loading = false

  constructor(private readonly client: QueryClient) {}

  async loadAgain(...changed: QueryKey[]) {
    changed.forEach((key) => this.waiting.set(JSON.stringify(key), key))
    if (this.loading) {
      return
    }
    this.loading = true
    while (this.waiting.size > 0) {
      const now = [...this.waiting.values()]
      this.waiting.clear()
      // Only the data that is on the screen is really loaded.
      await Promise.all(now.map((queryKey) => this.client.invalidateQueries({ queryKey })))
      await new Promise((resolve) => setTimeout(resolve, PAUSE_BETWEEN_LOADS))
    }
    this.loading = false
  }
}
