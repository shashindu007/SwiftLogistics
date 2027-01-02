import type { ReactNode } from 'react'

/** The role "alert" makes a screen reader read the text at once. */
export function ErrorBox({ children }: { children: ReactNode }) {
  return (
    <div role="alert" className="rounded-md border border-danger/40 bg-danger/5 px-4 py-3 text-sm text-danger">
      {children}
    </div>
  )
}
