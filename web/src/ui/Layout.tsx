import { useMutation } from '@tanstack/react-query'
import { NavLink, Outlet } from 'react-router'
import { request } from '../api/client'
import { useLiveUpdates } from '../live/useLiveUpdates'
import { leaveTo, useSession } from '../session/session'

export interface MenuItem {
  to: string
  label: string
}

/** The frame of every page after the login. */
export function Layout({ menu }: { menu: MenuItem[] }) {
  const session = useSession().data
  useLiveUpdates(session !== undefined && !session.ended)
  const loggingOut = useMutation({
    mutationFn: () => request('POST', '/auth/logout'),
    onSuccess: () => leaveTo('/login'),
  })

  return (
    <div className="min-h-dvh">
      <header className="bg-brand text-white">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center gap-x-6 gap-y-2 px-4 py-3">
          <span className="font-semibold tracking-tight">SwiftLogistics</span>
          <nav className="flex flex-wrap gap-1">
            {menu.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end
                className={({ isActive }) =>
                  `rounded-md px-3 py-2 text-sm hover:bg-brand-dark ${isActive ? 'bg-brand-dark font-medium' : ''}`
                }
              >
                {item.label}
              </NavLink>
            ))}
          </nav>
          <div className="ml-auto flex items-center gap-4 text-sm">
            <span className="max-w-48 truncate">{session?.account?.name}</span>
            <button type="button" className="py-2 underline" onClick={() => loggingOut.mutate()}>
              Log out
            </button>
          </div>
        </div>
        {loggingOut.isError && (
          <p role="alert" className="bg-danger px-4 py-2 text-center text-sm">
            You are still logged in. {loggingOut.error.message}
          </p>
        )}
      </header>
      <main className="mx-auto max-w-5xl px-4 py-8">
        <Outlet />
      </main>
    </div>
  )
}
