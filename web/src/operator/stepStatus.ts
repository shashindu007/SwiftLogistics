import type { Step } from '../api/types'

interface StepText {
  label: string
  color: string
}

const QUIET = 'border-line bg-white text-ink'
const GOOD = 'border-brand bg-brand/15 text-brand'
const WAITS = 'border-signal bg-signal/20 text-ink'
const BAD = 'border-danger bg-danger text-white'

/** A new status in the contract does not compile until it has a text here. */
export const STEP_STATUS: Record<Step['status'], StepText> = {
  RUNNING: { label: 'Running', color: QUIET },
  DONE: { label: 'Done', color: GOOD },
  WAITING: { label: 'Waits, tried again by itself', color: WAITS },
  REFUSED: { label: 'Refused', color: QUIET },
  UNDO_WAITING: { label: 'Cancelling, tried again by itself', color: WAITS },
  NEEDS_ATTENTION: { label: 'Needs attention', color: BAD },
  UNDONE: { label: 'Cancelled', color: QUIET },
}
