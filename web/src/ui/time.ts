const MINUTES = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short' })
const SECONDS = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'medium' })

const DAY = new Intl.DateTimeFormat('en-GB', { dateStyle: 'full', timeZone: 'UTC' })
/** The Canadian format is the one of the API: 2027-01-05. */
const DAY_IN_SRI_LANKA = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Colombo',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})

/** The day of the drivers, also when this computer is in another country. */
export function today(): string {
  return DAY_IN_SRI_LANKA.format(new Date())
}

/** A day without a time, for example 2027-01-05. */
export function showDay(day: string): string {
  const date = new Date(day)
  return Number.isNaN(date.getTime()) ? day : DAY.format(date)
}

/** The server sends UTC. The user sees the time of their own computer. */
export function showMinutes(time: string): string {
  return MINUTES.format(new Date(time))
}

export function showSeconds(time: string): string {
  return SECONDS.format(new Date(time))
}
