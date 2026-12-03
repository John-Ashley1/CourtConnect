# CourtConnect – final report notes

Working notes for the final report: what was built for each functional requirement (FR), its status, the rules
it follows, how it was tested, and known issues. Requirement IDs follow the CourtConnect SRS v1.0
(`IT342_G01_Loquillano_JohnAshley_CourtConnect_SRS.pdf`). FR-067 to FR-075 are "Won't Have" and are not built
(FR-075, no automated refunds, is why refunds are tracked manually).

**Deviations from the SRS**
- Online payment uses **Xendit** (test mode) instead of PayMongo (FR-022 – FR-025). Same flow: payment request,
  hosted checkout with GCash, Maya and cards, verified confirmation, booking update.
- Maps use **OpenStreetMap** instead of Google Maps Platform (FR-010, FR-029, FR-034): Nominatim for addresses,
  Leaflet with OpenStreetMap tiles for the map. No API keys and no billing. Directions open Google Maps' public
  directions link (no key needed).

Status key: ✅ Done · ⚠️ Partial · ❌ Not started

## FR coverage

| FR | Priority | Status | What was built / evidence |
|---|---|---|---|
| FR-001 | Must | ✅ | Player registration (`POST /api/auth/register`, `Register.jsx`), password rule |
| FR-002 | Must | ✅ | Login (`POST /api/auth/login`), player and administrator sign-in pages |
| FR-003 | Must | ✅ | JWT authentication on every protected endpoint; sign-out everywhere via `token_version` |
| FR-004 | Must | ✅ | `@PreAuthorize` role checks, ownership checks in services, role-based menus and route guards |
| FR-005 | Should | ✅ | Profile view/update, change password, forgot/reset password |
| FR-006 | Should | ✅ | System admin: list accounts, change role, activate/deactivate (`/api/admin/users`) (module 6) |
| FR-007 | Must | ✅ | Facility registration (`POST /api/facilities`) |
| FR-008 | Must | ✅ | Court add, edit, remove (`/api/facilities/{id}/courts`, `/api/courts/{id}`) |
| FR-009 | Must | ✅ | Court name, sport, indoor/outdoor, rate, photo (https link), location from the facility |
| FR-010 | Must | ✅ | Address → coordinates with OpenStreetMap Nominatim (policy-compliant); approximate location when not found (module 2) |
| FR-011 | Must | ✅ | Operating hours and slot length per court (`PUT /api/courts/{id}/hours`) |
| FR-012 | Must | ✅ | Find courts, court details |
| FR-013 | Must | ✅ | `SlotGenerator` (14 days ahead, nightly top-up) |
| FR-014 | Must | ✅ | Slot statuses Available / Pending / Booked / Blocked |
| FR-015 | Must | ✅ | Booking request for one or more consecutive slots |
| FR-016 | Must | ✅ | Row locks plus DB check `ck_time_slot_holder` |
| FR-017 | Must | ✅ | Same; tested in `BookingRulesTest` |
| FR-018 | Must | ✅ | Facility booking records: confirm, cancel |
| FR-019 | Must | ✅ | `BookingExpiry` releases unpaid holds after the court's payment time limit |
| FR-020 | Should | ✅ | Block / unblock slots (`Schedule.jsx`) |
| FR-021 | Must | ✅ | Fee = rate × hours, shown before payment |
| FR-022 | Must | ✅ | Xendit invoice per payment attempt (`XenditClient`, `PaymentService.startCheckout`) |
| FR-023 | Must | ✅ | GCash, Maya, cards on Xendit's checkout (tested with real test payments) |
| FR-024 | Must | ✅ | Webhook with callback token + API re-check; check on return |
| FR-025 | Must | ✅ | Paid → booking Confirmed, slots Booked |
| FR-026 | Must | ✅ | Unique booking code shown as a QR code |
| FR-027 | Should | ✅ | Booking details page for every status, payment history, refund status, check-in shown (module 1) |
| FR-028 | Should | ✅ | QR check-in: camera scan or typed code, server rules (module 1) |
| FR-029 | Must | ✅ | Interactive OpenStreetMap map (Leaflet), one marker per facility (module 2) |
| FR-030 | Must | ✅ | Marker popup: facility's courts, sport, rate, open slots for the date, View slots (module 2) |
| FR-031 | Must | ✅ | Sport filter, list and map in sync |
| FR-032 | Must | ✅ | Date and distance (2/5/10 km) filters, list and map in sync |
| FR-033 | Must | ✅ | Browser location (with consent), blue dot, haversine distances; Cebu City when denied |
| FR-034 | Should | ✅ | Directions open Google Maps in a new tab (module 2) |
| FR-035 | Could | ✅ | Sort by distance or rate |
| FR-036 | Must | ✅ | OpenWeatherMap 5-day / 3-hour forecast API (`WeatherService`, module 3) |
| FR-037 | Must | ✅ | Uses the outdoor court's facility latitude/longitude; indoor courts skip the forecast |
| FR-038 | Must | ✅ | Forecast block covering the selected date and time (Court details, booking details, Home) |
| FR-039 | Should | ✅ | Temperature, feels like, condition, chance of rain, rainfall, wind, humidity, rain warning |
| FR-040 | Should | ✅ | Clear message when the forecast can't be retrieved (no key, rejected key, outage, too far ahead) |
| FR-041 | Must | ✅ | Players post open games (`POST /api/games`, Post a game page) (module 4) |
| FR-042 | Must | ✅ | Title, sport, date and start, duration, location, players needed (incl. host) |
| FR-043 | Must | ✅ | Upcoming games by other players (`GET /api/games`), sport and open-spots filters; Home preview |
| FR-044 | Must | ✅ | Request to join (one per game; not own, started, closed or full games) |
| FR-045 | Must | ✅ | Host approves or declines (`PATCH /api/join-requests/{id}`); host can close the game |
| FR-046 | Should | ✅ | Open / Full / Closed, players joined, spots left, my request status |
| FR-047 | Could | ✅ | Skill level: Any level, Beginner, Intermediate, Advanced |
| FR-048 | Must | ✅ | Confirmation → in-app + push to the player's devices (module 5) |
| FR-049 | Must | ✅ | Cancellation (both sides) and schedule change (court hours no longer cover a booking) → in-app + push |
| FR-050 | Must | ✅ | `BookingReminder`: one reminder per confirmed booking, 2 hours before (configurable), in-app + push |
| FR-051 | Must | ✅ | Host notified of each join request, in-app + push (modules 4 and 5) |
| FR-052 | Must | ✅ | My bookings (Current / Previous) |
| FR-053 | Must | ✅ | Player cancels before the start |
| FR-054 | Must | ✅ | Cancellation releases slots; paid payment → Refund due |
| FR-055 | Must | ✅ | `push_token`: token saved when the user turns on push on a device; removed on sign-out, password change, or when invalid |
| FR-056 | Must | ✅ | Firebase Cloud Messaging (Admin SDK) → service worker `public/sw.js`; needs the Firebase values to deliver (see known issues) |
| FR-057 | Should | ✅ | Notification list (player, facility admin) |
| FR-058 | Could | ✅ | Mark one / all as read |
| FR-059 | Must | ✅ | Every status change (and check-in, refund) recorded in `booking_event`; history shown to player and facility (module 6) |
| FR-060 | Must | ✅ | Facility booking records (own facilities only) |
| FR-061 | Must | ✅ | Facility report: bookings by status, paid value, refunds due, slot utilization, by court (7/30/90 days) |
| FR-062 | Must | ✅ | Peak booking hours (confirmed bookings by start hour), report and both dashboards |
| FR-063 | Should | ✅ | KPI cards, bar chart (recharts), by-court bars; Export PDF = print / Save as PDF with a print layout |
| FR-064 | Must | ✅ | Facility reports: facility administrators only, own facilities only (others 404, other roles 403) |
| FR-065 | Should | ✅ | System admin Facilities: every facility with administrator, courts, 30-day bookings, map |
| FR-066 | Should | ✅ | System admin dashboard: accounts by role, bookings by status, paid value, top facilities, peak hours, services |

---

## Module 1 · QR check-in and booking/payment details (FR-027, FR-028)

### What was built
- **Backend**
  - `GET /api/check-in/{code}` – verify a booking code (the content of the player's QR code).
  - `POST /api/check-in/{bookingId}` – check the player in; stores `checked_in_at` and `checked_in_by` on the booking.
  - Booking responses now include `checked_in_at` and `checked_in_by` (administrator's name).
  - Setting `app.checkin.opens-minutes-before=60`.
- **Frontend**
  - QR check-in page: **camera scanning** (jsQR, decoded in the browser), typed code, today's confirmed bookings
    with a Verify shortcut, payment shown (paid online with GCash / confirmed by the facility).
  - Fixed the code format check (real codes are `CC-YYMM-XXXXXX`, e.g. `CC-2611-AB3CD4`).
  - Booking details page (FR-027) for **every** status: QR + check-in for Confirmed, "waiting for payment" for
    Pending, what happened for Cancelled/Expired, payment and refund details.
  - "Checked in" shown in My bookings, the booking details page and Booking records; "Details" link on every booking.
- SQL: `docs/sql/final.sql` (booking.checked_in_at, booking.checked_in_by).

### Rules (enforced by the server)
1. Only a facility administrator, only for bookings at **their own** facilities (another facility's code answers
   "not found", so codes can't be probed). Players get 403.
2. Only **Confirmed** bookings (paid online or confirmed by the facility). Pending, Cancelled and Expired are refused.
3. Only on the booking's **date**, from **60 minutes before the start** until the **end** time.
4. Only **once**: a second check-in is refused with the time and the administrator who did it.
5. Codes are trimmed and upper-cased; anything not shaped `CC-YYMM-XXXXXX` is refused with a field error.

### Tests
- `CheckInTest` (3 tests): own facility only, code normalisation and format, wrong role; check-in once with
  who/when, visible to player and records; refused for Pending, Cancelled, another day, before the window, after the end.
- Browser test (real backend, headless Edge with a fake camera showing the player's QR): scan → verify → check in.

### Known issues / limits
- The camera needs a secure address: `https://` or `http://localhost`. On a phone opened over the local network
  (`http://192.168…`) browsers block the camera; the typed code still works. Use an https tunnel to test the camera on a phone.
- jsQR is loaded only when the camera starts (≈ 47 kB gzipped).

---

## Module 2 · Map and court discovery (FR-010, FR-029 – FR-035)

### What was built
- **Geocoding (FR-010)** – `Geocoder` calls OpenStreetMap Nominatim
  (`/search?format=json&limit=1&countrycodes=ph&q=<address>`), following its usage policy:
  - User-Agent `CourtConnect/1.0 (school project; <MAIL_USERNAME>)` (just `(school project)` if MAIL_USERNAME isn't set);
  - at most 1 request per second (`app.geocoding.min-interval-ms=1100`);
  - results cached in memory (same address, any spacing/case = no new request; up to 500 addresses). Outages aren't cached.
- **Approximate locations** – `facility.geocoded` (boolean, default true). If the address isn't found or Nominatim is
  down, the facility is **still saved** at the city's centre (looked up the same way) or, failing that, Cebu City,
  with `geocoded = false`. The admin sees "Location is approximate. Check the address." (toast after saving, badge and
  warning on the facility card). Before module 2 such a facility was refused instead.
- **Map (FR-029, FR-030)** – Leaflet 1.9.4 + react-leaflet 4.2.1 with OpenStreetMap tiles and the required
  "© OpenStreetMap contributors" attribution. One shared component (`MapView` → `LeafletMap`, loaded only on pages with a map):
  - Find courts: draggable/zoomable map, one marker per facility, fitted to all markers (Cebu City when there are none);
    marker popup with the facility's matching courts, sport, rate, open slots for the selected date, View slots, directions.
  - Court details, facility admin Facilities, system admin Facilities: small static map with the facility's marker.
  - Approximate facilities: orange marker, tooltip "Approximate location", "(approximate location)" in the marker title.
- **List ↔ map (FR-031, FR-032)** – sport and date filters update both; hovering or focusing a court card highlights its
  marker; clicking a card selects the facility (popup opens, card outlined); clicking a marker selects it.
- **Location (FR-033)** – "Use my location" asks permission, shows a blue dot, distances are haversine (backend) from
  that point; "Stop using my location" returns to Cebu City. Denied/unavailable → Cebu City with a message.
- **Distance filter and sort (FR-032, FR-035)** – within 2/5/10 km; nearest first or lowest rate first.
- **Directions (FR-034)** – `https://www.google.com/maps/dir/?api=1&destination=<lat>,<lng>` in a new tab, on every court
  card, the map popup, Court details and the booking details page.
- SQL: `docs/sql/final.sql` (facility.geocoded). `increment-3.sql` no longer drops a `geocoded` column.
- Removed: the placeholder grid map; no Google Maps key is used anywhere (`GOOGLE_MAPS_API_KEY` can be deleted from backend/.env).

### Rules
1. Geocode only when a facility is created, when its address changes, or while its location is still approximate
   (so fixing a typo, or Nominatim coming back, corrects it). Same address + exact location = no request.
2. Saving never fails because of the map service; invalid input (empty fields, bad phone) is refused before any lookup.
3. Distances are straight-line (haversine), rounded to 0.1 km; the player's location is used only for that search and not stored.
4. If tiles can't load (offline, blocked), the page shows "Map unavailable right now" and the list keeps working.

### Tests
- `GeocoderTest` (4, real Geocoder against a local stand-in for Nominatim): request format and User-Agent; caching of
  found and not-found addresses; ≥1 s between requests; outages return nothing and aren't cached.
- `FacilityCourtTest` (updated): exact position; not found → city centre + geocoded=false; service down → Cebu City;
  re-lookup only when the address changes or the location is approximate; players see the flag.
- Browser test with the **real** Nominatim and OpenStreetMap tiles (34 checks): Banilad and Lahug addresses geocoded inside
  Cebu City at different spots; fake address → approximate (orange marker, badge); popup content; View slots; sport/date/
  distance filters; sort by rate; hover/click sync; location granted (blue dot, nearest first from IT Park) and denied;
  directions links; 390 px layout (map 220 px above the list, slide-in menu over the map); tiles blocked → message, list works.

### Known issues / limits
- Nominatim's public server is for light use (a school project registering facilities by hand is fine). The cache is
  in memory, so it empties when the backend restarts.
- Small facilities or new streets may not be on OpenStreetMap yet; they show as approximate until the address is adjusted
  (e.g. use the barangay and city).
- `npm audit`: 2 moderate advisories in dependencies that predate this module (esbuild in Vite's dev server, react-router);
  to review in the cleanup step.

---

## Module 3 · Weather for outdoor courts (FR-036 – FR-040)

### What was built
- **Backend** – `WeatherService` + `GET /api/courts/{courtId}/weather?date=YYYY-MM-DD&time=HH:mm` (any signed-in user).
  - Calls OpenWeatherMap `/data/2.5/forecast?lat=&lon=&units=metric&appid=` with the court's facility coordinates (FR-036, FR-037).
  - Picks the 3-hour block that covers the playing time, in the facility's time zone (Asia/Manila), plus all blocks of that day (FR-038).
  - Returns temperature, feels like, condition and description, icon, chance of rain (%), rainfall (mm), wind (km/h), humidity (FR-039).
  - Always answers 200 with a `status`: OK, INDOOR, PAST, NOT_YET (beyond the ~5-day forecast), NOT_CONFIGURED (no key),
    UNAVAILABLE (key rejected, service down, timeout) and a message for the page (FR-040).
  - Cache per location (~1 km) for 30 minutes (`app.weather.cache-minutes`); failures are remembered for 1 minute so a broken
    key or outage isn't hammered. The key is never logged (errors log only their type, since an error message could contain the URL).
- **Frontend** – `WeatherCard` (full and compact):
  - Court details: forecast for the selected date and the picked slot's time (midday when no time is picked yet).
  - Booking details: "Weather at your playing time" for upcoming outdoor bookings.
  - Player Home: one line under the next booking (e.g. "26°C · Light rain · 72% rain").
  - Rain warning when the chance of rain is ≥ 60% or rainfall ≥ 1 mm; the rest of the day's blocks on request; OpenWeather attribution;
    note when the facility's location is approximate.
- Setting: `OPENWEATHER_API_KEY` in backend/.env (git-ignored). Missing or rejected → "Weather forecast isn't available right now."

### Rules
1. Only outdoor courts get a forecast; indoor courts say the weather won't affect the game (no API call).
2. Past times (more than 3 hours ago) and dates beyond the forecast range get a message instead of a forecast.
3. The page never fails because of the weather service; booking works the same with or without a forecast.

### Tests
- `WeatherServiceTest` (5, real service against a local stand-in with OpenWeatherMap's JSON): block selection across the
  UTC/Manila offset (18:00 → 17:00–20:00 block), values and units, request parameters, caching, indoor/past/too far ahead,
  missing key, rejected key (cached 1 minute), service down, approximate location flag.
- `WeatherApiTest`: sign-in required, NOT_CONFIGURED without a key, INDOOR, bad date/time → 400, unknown court → 404.
- Browser test (real backend → local OpenWeatherMap stand-in): Court details before/after picking a time, all details and the
  rain warning, the day's blocks, indoor message, 6 days ahead message, booking details, Home line, 390 px, key rejected →
  message while slots and booking still work, and recovery a minute later.

### Known issues / limits
- The key answered 401 "Invalid API key" right after it was created (2026-11-28); new OpenWeatherMap keys take up to a few
  hours to activate. Re-tested 2026-12-01: **working** (HTTP 200, 40 forecast blocks for Cebu City, CourtConnect endpoint returns OK).
- The free forecast covers about 5 days in 3-hour blocks, so a 1-hour booking shows the block it falls in.
- Condition icons load from openweathermap.org; if they can't load, the text still describes the weather.

---

## Module 4 · Find Players (FR-041 – FR-047, FR-051 in-app)

### What was built
- **Database** – `open_game` and `join_request` (see `docs/sql/final.sql`, ERD updated). One request per player per game
  (unique `game_id, player_id`).
- **Backend** (`GameService`, `GameController`, players only):
  - `POST /api/games` – post a game; `GET /api/games?sport=&status=OPEN` – other players' upcoming games with my request;
    `GET /api/games/mine` – games I host with all join requests; `POST /api/games/{id}/join-requests` – ask to join;
    `PATCH /api/join-requests/{id}` – host approves/declines; `POST /api/games/{id}/close`; `GET /api/join-requests/mine`.
  - Notifications (in-app, type GAME): host gets each request (FR-051); requester gets approved/declined; when a game is
    closed, pending requesters are told their request was declined and approved players that it was closed.
- **Frontend** – the existing Open games, Post a game and My games pages now work end to end (they showed "later increment"
  before); server field errors are shown on the right form fields; started games can't be changed; Home lists the next
  three games with open spots.

### Rules (enforced by the server)
1. Players only (facility and system administrators get 403). Other players see only names, never email or phone.
2. A game: title 1–60 characters, one of the five sports, start in the future and at most 60 days ahead, 30–480 minutes,
   location 1–160 characters, 2–30 players including the host, skill level from the list (default Any level).
3. Browsing shows other players' games that haven't started and aren't closed, soonest first.
4. Requests: not for your own game, not after it starts, not when closed or full; one per game (a declined player can't ask again).
5. Only the host can answer, only pending requests, only before the game starts and while it isn't closed. Approving can't
   exceed the players needed; the approval that fills the last spot makes the game **Full**. The game row is locked while
   answering, so two approvals can't overfill it.
6. Closing: only the host, once; pending requests become Declined; everyone involved is notified.

### Tests
- `GameTest` (3): posting and every validation rule, roles (403/401); browsing (own game hidden, sport filter, my_request),
  requests (duplicate, own game), host notification, respond (not host 404, bad status 400, answered twice 409), approve →
  players joined, last spot → Full, approve when full 409, open-spots filter, decline and its notification, host view without
  contact details; close (pending declined, approved told, closed twice 409, joining closed 409, hidden from browsing);
  started games (hidden, joining and answering refused, still listed for the host).
- Browser test (23 checks, 4 players): form validation and live preview, posting, browsing, request, host notification,
  approve ×2 → Full, Approve disabled when full, decline, players' views and notifications, asking again refused, closing
  a game, sport and open-spots filters, 390 px.

### Known issues / limits
- There's no "leave game" for approved players, and the host can't remove an approved player.
- Posting a game doesn't reserve a court; the page says to book the slot separately.
- Push notifications for join requests come with Firebase in module 5 (in-app notifications work now).

---

## Module 5 · Notifications and push (FR-048 – FR-058)

### What was built
- **One path for every notification** – `NotificationService.send` saves the in-app notification (FR-057) and, after the
  database change commits, pushes it in the background to all of the user's devices (FR-056). A rolled-back change sends
  nothing. So every existing event now also pushes: booking confirmed (FR-048), cancelled by player or facility (FR-049),
  payment/refund updates, join requests and answers (FR-051), game closed.
- **New events**
  - Reminders (FR-050): `BookingReminder` runs every minute and reminds each confirmed booking once,
    `app.reminders.lead-minutes` (120) before it starts; bookings made later than that are reminded right away.
  - Schedule change (FR-049): when a facility changes a court's hours and an upcoming booking falls outside them, the
    player gets a "Schedule change" notification (the booking stays valid) and the administrator gets a summary.
- **Push tokens (FR-055)** – `push_token` table; `POST /api/push/tokens`, `POST /api/push/tokens/unregister` (token in the
  body, never in a URL), `GET /api/push/status`, `POST /api/push/test`. Max 10 devices per user (oldest dropped); a
  browser used by another user moves to them; removed on sign-out from that device, on password change/reset (all
  devices), and when Firebase says a token is dead.
- **Firebase (FR-056)** – `PushSender` with firebase-admin 9.9.0, on only when `FIREBASE_CREDENTIALS` points to the
  service-account JSON (kept outside the project). Data-only messages {title, body, link, tag}; the service worker
  `public/sw.js` shows them, opens the right page when tapped, and refreshes the unread count in open tabs. The service
  worker needs no Firebase code or keys. Web SDK firebase 13.3.0, loaded only when someone turns push on.
- **Frontend** – Notifications page (player and facility admin): push card with every state (not available, needs https,
  browser can't / iPhone needs the installed app, blocked, on with "Send a test" and "Turn off", off with "Turn on");
  Home "Latest notifications" shows the last three; booking details explains the 2-hour reminder.
- SQL: `docs/sql/final.sql` (push_token, booking.reminder_sent_at).

### Rules
1. Notifications are only for the signed-in user; tokens can only be removed by their owner.
2. Push never blocks or breaks an action: it is sent after commit, on a background thread, and failures are only logged.
3. No Firebase values → push is off and says "Push notifications aren't available right now"; in-app notifications,
   reminders and schedule-change notices still work.
4. Firebase secrets: the service-account JSON is outside the repo; the web config is in git-ignored frontend/.env only.

### Tests
- `NotificationPushTest` (4, Firebase mocked): register/unregister rules, ownership, max 10 devices; a join request pushes
  to the host with title/body/link; a rolled-back change pushes nothing; dead tokens are removed; push off → nothing sent,
  in-app still saved; password change forgets all devices; reminders (only within 2 hours, once, not for started
  bookings); schedule change notifies player and administrator, booking stays confirmed.
- Browser check without Firebase values (15): reminder and schedule change appear (list, Home, facility side), push card
  "not available", test push refused, service worker served, booking reminder note, sign-out still works.
- **Not yet tested: real delivery to a device**, because the Firebase project values aren't set yet (see below).

### Known issues / limits
- Real push delivery needs the Firebase project values (frontend/.env VITE_FIREBASE_*, VITE_FIREBASE_VAPID_KEY;
  backend/.env FIREBASE_CREDENTIALS). Until then FR-056 is built but unverified on a real device.
- iPhone: web push only from the installed app (Add to Home Screen, iOS 16.4+), which module 8 (PWA) enables.
- If a session simply expires, that browser keeps its token until someone signs in and out or turns push off there.

---

## Module 6 · Reports and administration (FR-006, FR-059, FR-061 – FR-066)

### What was built
- **Accounts (FR-006)** – `app_user.status` (ACTIVE / DEACTIVATED). `GET /api/admin/users`, `PATCH /api/admin/users/{id}`
  { role } or { status } (system administrators only). A role change or deactivation ends that person's sessions and
  push devices at once; a role change also sends them a notification. Deactivated accounts can't sign in ("This account
  has been deactivated…", checked after the password so it doesn't reveal which emails exist) or use old sessions.
- **Booking history (FR-059)** – `booking_event` is now written at every change: booked (player), confirmed (facility or
  online payment, including a late payment that still confirms), cancelled (player or facility), expired (system),
  checked in, refund marked. `GET /api/bookings/{id}/history` (player, own; no staff names) and
  `GET /api/facility-bookings/{id}/history` (facility, own facilities; with names). Shown as a timeline on the player's
  booking details and in a History dialog in Booking records.
- **Facility reports (FR-061 – FR-064)** – `GET /api/reports/facility?days=7|30|90&facilityId=`: total and by status
  (by playing date), paid value (confirmed and paid online), refunds due, slot utilization (booked ÷ bookable slots),
  peak hours 6 AM – 9 PM (confirmed bookings by start hour), confirmed bookings by court. Reports page (7/30/90 days,
  facility filter, KPIs, chart, by court); facility dashboard shows the last 7 days' peak hours.
- **Export PDF** – prints the report with a print layout (menus and filters hidden, title line with facility and dates);
  "Save as PDF" in the print dialog gives the PDF. (Replaces the "comes later" dialog.)
- **System administrator (FR-065, FR-066)** – `GET /api/admin/facilities` (every facility, administrator, courts,
  confirmed bookings in 30 days, map) and `GET /api/admin/summary?days=7|30|90` (accounts by role and deactivated,
  facilities, courts, bookings by status, paid value, top 5 facilities, peak hours, whether Xendit / OpenWeatherMap /
  Firebase are set up on the server). The admin dashboard shows all of it (no placeholders left).
- SQL: `docs/sql/final.sql` (app_user.status with check, booking_event).

### Rules
1. System administrators can't change their own role or deactivate themselves; at least one active system administrator
   always remains.
2. Facility reports: only facility administrators, only their own facilities (another facility's id answers "not found").
   System administrators use the system-wide summary instead. Players get 403 everywhere here.
3. Periods: 7, 30 or 90 days ending today, by playing date; anything else is refused (400).
4. History is append-only (events can't be edited); players never see staff names.

### Tests
- `AdminReportTest` (3): user list (is_me), roles 403 for non-admins, own-account rules, bad role 400, unknown 404, role
  change signs out and notifies, deactivate (old session 401, login 403, wrong password still 401), reactivate; facility
  report counts by status, paid value, peak hour counts, by court, 30-day vs 7-day, facility filter, other admin's
  facility 404, roles 403, invalid period 400; system summary and facility monitoring; booking history for both sides
  (names only for the facility), other users 404.
- Browser run (18 checks): admin dashboard KPIs, top facilities, services, peak hours; deactivate a player → can't sign in;
  facility monitoring details; facility report numbers and peak sentence, Export PDF, dashboard chart, 403 for the system
  admin; facility history dialog; player history timeline.

### Known issues / limits
- A facility whose administrator is changed to another role stays listed for players, but nobody can manage it until a
  facility administrator role is given back (there is no "transfer facility" yet).
- Utilization only counts slots that exist: courts added recently have no past slots, so their utilization starts at 0.
