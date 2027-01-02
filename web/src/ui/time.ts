const MINUTES = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short' })
const SECONDS = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'medium' })

/** The server sends UTC. The user sees the time of their own computer. */
export function showMinutes(time: string): string {
  return MINUTES.format(new Date(time))
}

export function showSeconds(time: string): string {
  return SECONDS.format(new Date(time))
}
