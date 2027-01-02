import { useSearchParams } from 'react-router'

/** Reads ?page=2 from the address and returns 1, because the first page of the server has the number 0. */
export function usePageNumber(): number {
  const [search] = useSearchParams()
  const page = Number(search.get('page') ?? 1)
  return Number.isInteger(page) && page >= 1 ? page - 1 : 0
}
