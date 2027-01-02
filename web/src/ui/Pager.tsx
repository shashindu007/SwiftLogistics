import { Link } from 'react-router'

interface Props {
  /** The first page has the number 0. */
  page: number
  size: number
  total: number
  /** More of the address that must stay, for example "&show=attention". */
  more?: string
}

/** The address of the browser has the page, so "back" and a refresh work. There, the first page has the number 1. */
export function Pager({ page, size, total, more = '' }: Props) {
  const pages = Math.max(1, Math.ceil(total / size))
  const style = 'inline-flex min-h-11 items-center rounded-md border border-line bg-white px-4 hover:border-brand'
  return (
    <nav aria-label="Pages" className="mt-4 flex items-center gap-4 text-sm">
      {page > 0 && (
        <Link to={`?page=${page}${more}`} className={style}>
          Newer
        </Link>
      )}
      <span className="text-muted">
        Page {page + 1} of {pages}
      </span>
      {page + 1 < pages && (
        <Link to={`?page=${page + 2}${more}`} className={style}>
          Older
        </Link>
      )}
    </nav>
  )
}
