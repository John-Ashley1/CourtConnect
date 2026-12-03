/* CourtConnect service worker – push notifications (FR-056).
 * The backend sends Firebase Cloud Messaging *data* messages { title, body, link, tag }. They arrive here as standard
 * Web Push events, so this file needs no Firebase code and no keys. It shows the notification, opens the right page
 * when it's tapped, and tells open CourtConnect tabs to refresh their unread count.
 */
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', (event) => event.waitUntil(self.clients.claim()))

self.addEventListener('push', (event) => {
  let msg = {}
  try {
    const payload = event.data ? event.data.json() : {}
    msg = payload.data || payload            // FCM wraps our fields in "data"
  } catch {
    msg = { body: event.data ? event.data.text() : '' }
  }
  const title = msg.title || 'CourtConnect'
  const options = {
    body: msg.body || 'You have a new notification.',
    tag: msg.tag || 'courtconnect',
    renotify: true,
    data: { link: msg.link || '/' },
    icon: '/favicon.svg',
    badge: '/favicon.svg',
  }
  event.waitUntil((async () => {
    await self.registration.showNotification(title, options)
    const tabs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    tabs.forEach((c) => c.postMessage({ type: 'cc-push', title, body: options.body }))
  })())
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const link = new URL((event.notification.data && event.notification.data.link) || '/', self.location.origin).href
  event.waitUntil((async () => {
    const tabs = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    const same = tabs.find((c) => new URL(c.url).origin === self.location.origin)
    if (same) { await same.focus(); return same.navigate(link) }
    return self.clients.openWindow(link)
  })())
})
