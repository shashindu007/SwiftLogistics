import type { ReactNode } from 'react'

/** A small page in the middle of the screen, for example the login. */
export function Card({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className="mx-auto mt-10 max-w-md px-4 sm:mt-20">
      <p className="mb-6 font-semibold tracking-tight text-brand">SwiftLogistics</p>
      <div className="rounded-lg border border-line bg-white p-6">
        <h1 className="mb-5 text-xl font-semibold">{title}</h1>
        {children}
      </div>
    </main>
  )
}
