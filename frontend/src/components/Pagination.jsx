import Button from './Button'

/**
 * Previous / Next controls for a page from the API ({ page, size, total_items, total_pages }; page is 0-based).
 * Hidden when everything fits on one page. `busy` disables both buttons while the next page loads.
 */
export default function Pagination({ data, onPage, busy, label = 'items' }) {
  if (!data || data.total_pages <= 1) return null
  const first = data.page * data.size + 1
  const last = Math.min(data.total_items, first + data.items.length - 1)
  return (
    <nav className="pager row-wrap center mt-16" aria-label={`Pages of ${label}`}>
      <Button variant="sec" size="sm" icon="chevronLeft" disabled={busy || data.page === 0} onClick={() => onPage(data.page - 1)}>Previous</Button>
      <span className="muted small" aria-live="polite">
        {first}–{last} of {data.total_items} {label} · page {data.page + 1} of {data.total_pages}
      </span>
      <Button variant="sec" size="sm" disabled={busy || data.page + 1 >= data.total_pages} onClick={() => onPage(data.page + 1)}>Next</Button>
    </nav>
  )
}
