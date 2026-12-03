import { Link } from 'react-router-dom'
import Icon from './Icon'

/**
 * Button or link styled as a button.
 *   variant: 'pri' (green) | 'sec' (outline) | 'dan' (red) | 'navy' | 'link' | 'ghost'
 *   size: 'sm'  · block: full width · busy: spinner + disabled · icon: Icon name
 *   to: renders a router <Link> instead of a <button>
 *   href: renders an external link opening in a new tab (e.g. Google Maps directions)
 */
export default function Button({ variant = 'pri', size, block, busy, icon, to, href, className = '', type = 'button', disabled, children, ...rest }) {
  const cls = ['btn', variant, size, block && 'block', className].filter(Boolean).join(' ')
  const content = <>
    {busy ? <span className="spin" aria-hidden="true" /> : icon && <Icon name={icon} size={size === 'sm' ? 16 : 18} />}
    {children}
  </>
  if (to) return <Link className={cls} to={to} {...rest}>{content}</Link>
  if (href) return <a className={cls} href={href} target="_blank" rel="noopener noreferrer" {...rest}>{content}<span className="sr-only"> (opens in a new tab)</span></a>
  return (
    <button type={type} className={cls} disabled={disabled || busy} aria-busy={busy || undefined} {...rest}>
      {content}
    </button>
  )
}
