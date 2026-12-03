import { useState } from 'react'
import { useAsync } from '../hooks/useAsync'
import { browserSupport, clientConfigured, disablePush, enablePush, getPushStatus, isOnHere, permission, sendTestPush } from '../services/pushService'
import Button from './Button'
import Icon from './Icon'

const isIos = () => /iPhone|iPad|iPod/.test(navigator.userAgent)

/**
 * Push notifications for this device (FR-055, FR-056): turn on / off, send a test. Shows why push isn't possible when
 * it isn't (not set up, browser can't, blocked) – the notification list below works either way.
 */
export default function PushSettings({ userId }) {
  const status = useAsync(() => getPushStatus(), [])
  const [on, setOn] = useState(() => isOnHere(userId))
  const [busy, setBusy] = useState(false)
  const [msg, setMsg] = useState(null) // { tone: 'ok' | 'err', text }
  const support = browserSupport()
  const serverOn = status.status === 'ready' && status.data.server_enabled
  const available = clientConfigured() && serverOn

  const run = async (fn, ok) => {
    setBusy(true); setMsg(null)
    try { await fn(); if (ok) setMsg({ tone: 'ok', text: ok }) }
    catch (ex) { setMsg({ tone: 'err', text: ex.message || 'Something went wrong. Try again.' }) }
    finally { setBusy(false) }
  }
  const turnOn = () => run(async () => { await enablePush(userId); setOn(true); status.reload() }, 'Push notifications are on for this device.')
  const turnOff = () => run(async () => { await disablePush(); setOn(false); status.reload() }, 'Push notifications are off for this device.')
  const test = () => run(() => sendTestPush(), 'Test sent. It should appear on this device in a few seconds.')

  let body, actions = null, tone = 'bn-info', icon = 'bell'
  if (status.status === 'loading') return null
  if (!available) {
    tone = 'bn-info'; icon = 'info'
    body = <span><b>Push notifications aren’t available right now.</b> Every update still appears on this page.</span>
  } else if (support === 'insecure') {
    body = <span><b>Push notifications need a secure (https) address.</b> Every update still appears on this page.</span>
  } else if (support !== 'ok') {
    body = isIos()
      ? <span><b>On iPhone, add CourtConnect to your Home Screen first</b> (Share → Add to Home Screen, iOS 16.4 or later), then turn on notifications there.</span>
      : <span><b>This browser can’t receive push notifications.</b> Every update still appears on this page.</span>
  } else if (on && permission() === 'granted') {
    tone = 'bn-ok'; icon = 'check'
    body = <span><b>Push notifications are on for this device.</b> You’ll get booking confirmations, cancellations, reminders and game requests here.</span>
    actions = <>
      <Button size="sm" variant="sec" onClick={test} busy={busy}>Send a test</Button>
      <Button size="sm" variant="sec" onClick={turnOff} disabled={busy}>Turn off</Button>
    </>
  } else if (permission() === 'denied') {
    tone = 'bn-warn'; icon = 'alert'
    body = <span><b>Notifications are blocked for this site.</b> Allow them in your browser’s site settings (the lock icon next to the address), then turn them on here.</span>
    actions = <Button size="sm" variant="sec" onClick={turnOn} busy={busy}>Try again</Button>
  } else {
    body = <span><b>Turn on push notifications</b> to get booking confirmations, reminders and game requests on this device, even when CourtConnect isn’t open.</span>
    actions = <Button size="sm" onClick={turnOn} busy={busy}>Turn on</Button>
  }

  return (
    <div className="push-settings mb-16">
      <div className={'banner ' + tone} role="region" aria-label="Push notifications">
        <Icon name={icon} />
        {body}
        {actions && <div className="row-wrap push-actions">{actions}</div>}
      </div>
      {msg && <p className={'small mt-8 ' + (msg.tone === 'ok' ? 'ok-text' : 'ferr')} role={msg.tone === 'ok' ? 'status' : 'alert'}>{msg.text}</p>}
    </div>
  )
}
