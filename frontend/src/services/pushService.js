import { request } from './client'

// Push notifications through Firebase Cloud Messaging (FR-055, FR-056).
// The Firebase web config comes from frontend/.env (VITE_FIREBASE_*), which git ignores. The Firebase library is
// loaded only when someone turns push on. The service worker (public/sw.js) needs no config: it just shows the
// data messages the backend sends.

const CONFIG = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY,
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID,
  messagingSenderId: import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID,
  appId: import.meta.env.VITE_FIREBASE_APP_ID,
}
const VAPID_KEY = import.meta.env.VITE_FIREBASE_VAPID_KEY
const TOKEN_KEY = 'cc_push_token', USER_KEY = 'cc_push_user'

const store = {
  get: (k) => { try { return localStorage.getItem(k) } catch { return null } },
  set: (k, v) => { try { localStorage.setItem(k, v) } catch { /* private mode */ } },
  del: (k) => { try { localStorage.removeItem(k) } catch { /* private mode */ } },
}

/** The web app has its Firebase settings (VITE_FIREBASE_* and the VAPID key). */
export const clientConfigured = () => Object.values(CONFIG).every(Boolean) && !!VAPID_KEY

/** 'ok' | 'insecure' (needs https or localhost) | 'unsupported' (no push in this browser, e.g. iPhone outside an installed app) */
export function browserSupport() {
  if (typeof window === 'undefined') return 'unsupported'
  if (!window.isSecureContext) return 'insecure'
  if (!('serviceWorker' in navigator) || !('PushManager' in window) || !('Notification' in window)) return 'unsupported'
  return 'ok'
}

export const permission = () => (typeof Notification === 'undefined' ? 'default' : Notification.permission)

/** Push is on for this browser and this user. */
export const isOnHere = (userId) => permission() === 'granted' && !!store.get(TOKEN_KEY) && store.get(USER_KEY) === String(userId)

/** { server_enabled, devices } – GET /api/push/status */
export const getPushStatus = () => request('/push/status')

/** Sends a test push to my devices. POST /api/push/test */
export const sendTestPush = () => request('/push/test', { method: 'POST' })

async function messaging() {
  const [{ initializeApp, getApps }, m] = await Promise.all([import('firebase/app'), import('firebase/messaging')])
  if (!(await m.isSupported())) throw Object.assign(new Error('This browser can’t receive push notifications.'), { code: 'unsupported' })
  const app = getApps().find((a) => a.name === 'courtconnect') ?? initializeApp(CONFIG, 'courtconnect')
  return { m, messaging: m.getMessaging(app) }
}

const deviceName = () => {
  const ua = navigator.userAgent
  const browser = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Browser'
  const os = /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iOS' : /Windows/.test(ua) ? 'Windows' : /Mac OS/.test(ua) ? 'macOS' : /Linux/.test(ua) ? 'Linux' : ''
  return os ? `${browser} on ${os}` : browser
}

/**
 * FR-055: asks the browser for permission, registers the service worker, gets this device's FCM token and stores it on
 * the server for the signed-in user. Throws an Error with a user-facing message when it can't.
 */
export async function enablePush(userId) {
  if (!clientConfigured()) throw new Error('Push notifications aren’t available right now.')
  const support = browserSupport()
  if (support === 'insecure') throw new Error('Push notifications need a secure (https) address.')
  if (support !== 'ok') throw new Error('This browser can’t receive push notifications.')
  const result = await Notification.requestPermission()
  if (result !== 'granted') throw Object.assign(new Error('Notifications are blocked for this site. Allow them in your browser’s site settings, then try again.'), { code: 'denied' })
  const registration = await navigator.serviceWorker.register('/sw.js')
  await navigator.serviceWorker.ready
  const { m, messaging: msg } = await messaging()
  let token
  try { token = await m.getToken(msg, { vapidKey: VAPID_KEY, serviceWorkerRegistration: registration }) }
  catch { throw new Error('Push notifications aren’t available right now. Try again later.') }
  if (!token) throw new Error('Push notifications aren’t available right now. Try again later.')
  await request('/push/tokens', { method: 'POST', body: { token, device: deviceName() } })
  store.set(TOKEN_KEY, token); store.set(USER_KEY, String(userId))
}

/** Turns push off on this device: the server forgets the token, and Firebase deletes it. */
export async function disablePush() {
  const token = store.get(TOKEN_KEY)
  store.del(TOKEN_KEY); store.del(USER_KEY)
  if (token) await request('/push/tokens/unregister', { method: 'POST', body: { token } }).catch(() => {})
  try { const { m, messaging: msg } = await messaging(); await m.deleteToken(msg) } catch { /* already gone */ }
}

/**
 * Signing out: tell the server to stop pushing to this device for this user (uses the still-valid sign-in, so call it
 * before the sign-in is cleared). Never blocks or fails sign-out.
 */
export function forgetPushOnSignOut() {
  const token = store.get(TOKEN_KEY)
  store.del(TOKEN_KEY); store.del(USER_KEY)
  if (token) request('/push/tokens/unregister', { method: 'POST', body: { token } }).catch(() => {})
}
