# CourtConnect · Project Hardening notes

Hardening phase (due Dec 10, 12:59 AM): no new features; only fixes, validation, security, data integrity,
external-integration resilience and tests for what already exists. One branch per task.

---

## 1. Fixed issues

Branch: `fix/outstanding-issues`.

Sources:
- Outstanding Issues ISS-01 – ISS-03 in `docs/Increment-3-Completion-Report.pdf`
- every "Known issues / limits" list in `docs/final-report-notes.md`

The project has no `CLAUDE.md`.

### 1.1 Every outstanding issue and known limit

| # | Source | Issue / limit | Result |
|---|---|---|---|
| ISS-01 | Increment 3 report | Online payment not integrated; bookings confirmed by the facility administrator | **Already fixed** in Increment 4 (Xendit, FR-022 – FR-025). The facility's confirm step stays as a fallback. |
| ISS-02 | Increment 3 report | Address not found → facility saved at an approximate map location | **Already handled**: flagged `geocoded = false`, shown as "Location is approximate"; the administrator can edit the address. The map data itself can't be fixed (see 1.3). |
| ISS-03 | Increment 3 report | Hours page offers whole hours only | **Already fixed** in Increment 4 (30-minute steps, 5:00 AM – 11:30 PM). **Regression test added** (1.2 c). |
| FR-059 | Notes, module 6 | Booking status-change log not written | **Already fixed** in Increment 4: every change writes a `booking_event`. **Checked in code** (1.2 d). |
| M6-1 | Notes, module 6 | Changing a facility administrator's role leaves their facilities with no manager | **Fixed** (1.2 a) |
| UI-1 | Prompt item 2 | Pages whose API is missing must not show errors | **Checked; all APIs exist.** Fallback wording fixed (1.2 b). |
| M2-3 | Notes, module 2 | `npm audit` advisories | **Not fixed here**: needs major upgrades (1.3) |
| M1-1 | Notes, module 1 | Camera needs `https://` or `localhost` | Can't fix in code (1.3) |
| M2-1 | Notes, module 2 | Nominatim is for light use; its cache empties on restart | Accepted limit (1.3) |
| M2-2 | Notes, module 2 | Small or new streets missing from OpenStreetMap | Can't fix in code (1.3) |
| M3-1 | Notes, module 3 | OpenWeatherMap key answered 401 when new | **Resolved**: working since 2026-12-01 |
| M3-2 | Notes, module 3 | Forecast in 3-hour blocks | API limit (1.3) |
| M3-3 | Notes, module 3 | Weather icons load from openweathermap.org | Already degrades: the text still describes the weather |
| M4-1 | Notes, module 4 | No "leave game"; host can't remove an approved player | Would be a new feature (1.3) |
| M4-2 | Notes, module 4 | Posting a game doesn't reserve a court | By design (1.3) |
| M4-3 | Notes, module 4 | Push for join requests "comes in module 5" | **Resolved** in module 5 (join requests push to the host) |
| M5-1 | Notes, module 5 | Real push delivery unverified (no Firebase values) | **Resolved, pending one manual check**: Firebase project `courtconnect-b03fe` set up 2026-12-08; backend logs "Push: Firebase Cloud Messaging on." Delivery to a device still needs a manual check. |
| M5-2 | Notes, module 5 | iPhone push only from the installed app (PWA) | Needs the PWA step (1.3) |
| M5-3 | Notes, module 5 | An expired session's browser keeps its push token | Not fixed (1.3) |
| M6-2 | Notes, module 6 | Utilization counts only slots that exist | Definition, not a bug (1.3) |

### 1.2 Fixes

**a) A facility administrator who manages facilities keeps that role (M6-1, data integrity, FR-006)**
- **Problem:**
  - A system administrator could change a facility administrator's role to Player or System Administrator.
  - That administrator's facilities stayed listed and bookable, but nobody could manage them: no confirming, cancelling, check-in, hours or refunds.
  - There is no "transfer facility" feature to recover them.
- **Fix:**
  - Backend: the role change is refused with 409, "<name> manages N facility/facilities, so their role can't change. To stop their access, deactivate the account instead." Deactivating is still allowed. The person isn't signed out by a refused change.
  - Users page: the Role menu is disabled for such accounts, with a tooltip saying why.
  - The confirm-dialog sentence that warned about unmanaged facilities is removed, because that state can no longer happen.
- **Files:**
  - `backend/src/main/java/com/courtconnect/AdminService.java`
  - `frontend/src/pages/admin/AdminUsers.jsx`
  - `backend/src/test/java/com/courtconnect/AdminReportTest.java`
- **Tested:**
  - Automated: `AdminReportTest.usersRolesAndActivation` creates a facility for the facility administrator, then checks:
    - role → PLAYER answers 409 "manages 1 facility"
    - the role is unchanged in the database
    - the old token still works
    - deactivation still works
  - Manual: see "Manual test steps".

**b) No raw errors for a missing API; "Not available yet" wording (prompt item 2)**
- **Checked:** every path the frontend calls (54) was compared with every backend mapping. All exist, including:
  - Find Players: `/games`, `/games/mine`, `/games/{id}/join-requests`, `/join-requests/...`
  - facility Reports: `/reports/facility`
  - admin Users and Facilities: `/admin/users`, `/admin/facilities`, `/admin/summary`

  So Open games, Post a game, My games, Reports and the admin pages are **working Increment 4 features**. They stay in the sidebar, because hiding them would remove delivered FRs (FR-041 – FR-047, FR-006, FR-061 – FR-066).
- **Fix:**
  - **Wording:** if a server without one of these endpoints is used (for example an older backend), Spring's generic 404/405 is already turned into a clean empty state instead of an error. Its text said "Available in a later increment", which is wrong after the last increment; it now says "**Not available yet** · This part of CourtConnect isn't available on this server right now. The rest of the app still works."
  - **Removed:** the unused "later increment" dashboard block and its CSS, and the "Uploading photos directly comes later." hint on the court form.
- **Files:**
  - `frontend/src/components/LaterIncrement.jsx`
  - `frontend/src/components/ErrorState.jsx`
  - `frontend/src/services/client.js`
  - `frontend/src/styles/app.css`
  - `frontend/src/pages/facility/Courts.jsx`
- **Tested:**
  - `npm run build` succeeds.
  - A text search finds no "later increment" or "comes later" left in `frontend/src`.
  - The path comparison above (script output: every frontend path has a backend mapping).

**c) ISS-03 regression test (half-hour hours)**
- The Hours page already offers 30-minute steps (`HoursSlots.jsx`: 5:00 AM – 11:30 PM). Nothing tested a half-hour opening and closing time end to end.
- New test `HoursSlotsTest.halfHourOpeningAndClosingTimes`:
  - opens 7:30 AM and closes 11:30 AM with 1-hour slots
  - expects slots at 7:30, 8:30, 9:30 and 10:30, the last ending at 11:30
- **File:** `backend/src/test/java/com/courtconnect/HoursSlotsTest.java`

**d) FR-059 status-change log verified**
- Every `Booking.setStatus` / `cancel` call is in `BookingService`, and each is followed by `record(...)`, which writes a `booking_event`:
  - booked
  - confirmed by the facility
  - confirmed by payment (including a late payment)
  - expired
  - cancelled by the player or the facility
- Check-in and refund events are also recorded. No bulk JPQL update changes booking status.
- Covered by `AdminReportTest.bookingHistory…` (player and facility timelines). No change needed.

### 1.3 Not fixed, and why

| # | Why it isn't fixed |
|---|---|
| M1-1 Camera over `http://192.168…` | Browsers allow the camera only on secure origins. It works on `localhost` and over `https` (a deployment or a tunnel). Typing the code is the fallback. |
| M2-1 Nominatim | Its usage policy allows light use only, which fits a facility being registered by hand. A shared cache would need new infrastructure. |
| M2-2 Missing streets | OpenStreetMap data, not CourtConnect code. The facility is flagged approximate and the address can be edited. |
| M2-3 `npm audit` | 9 advisories, 2 moderate and 7 high, in firebase, react-router-dom, vite/esbuild and websocket-driver. Every fix `npm audit` offers is a **major** upgrade: react-router-dom 7, vite 8, or firebase 9 (a downgrade). That's too risky inside this branch, so it goes to the security hardening branch. Most affect only the dev server or server-side rendering, which CourtConnect doesn't use. |
| M3-2 3-hour forecast | Free OpenWeatherMap forecast resolution. |
| M4-1 Leave game / remove player | New functionality; not allowed in this phase. |
| M4-2 Game doesn't reserve a court | By design: the page links to booking the slot separately. |
| M5-2 iPhone push | Needs the installable app (PWA), which is a separate step and not a hardening fix. |
| M5-3 Expired session keeps push token | The browser can't unregister without a valid session. A server-side cut-off (for example 24 h) would also stop booking reminders on devices that stay signed in, so the trade-off is left as is. Signing out or turning push off removes the token. |
| M6-2 Utilization | Utilization is defined as booked ÷ bookable slots in the period. A court added mid-period correctly has fewer bookable slots. |

### Manual test steps
1. **Facility administrator keeps the role:**
   - Sign in as the system administrator and open **Users**.
   - Find a facility administrator who has a facility: the Role menu is greyed out, and hovering explains why.
   - Click **Deactivate** for that person: it still works. Activate them again.
2. **Negative test, API:**
   - Send `PATCH /api/admin/users/{id}` `{"role":"PLAYER"}` for that person, for example from the browser console with your token.
   - Expect 409 with "manages 1 facility…".
   - That person's existing session keeps working.
3. **Allowed role change:** a facility administrator with no facility, or a player, can still change role (signed out, notified).
4. **Half-hour hours:**
   - As a facility administrator, open **Hours & Slots** and set Tuesday 7:30 AM – 11:30 AM with 1-hour slots, then save.
   - The schedule shows slots at 7:30, 8:30, 9:30 and 10:30.
5. **Not available yet:**
   - Stop the backend's games endpoint (or point the frontend at an older backend) and open **Open games**.
   - Expect a "Not available yet" panel and no red error.
   - With the current backend, the page works normally.

---

## 2. Validation & errors

Branch: `hardening/validation-security`. Automated tests: `ValidationSecurityTest` (6 tests) plus the existing suites. Full backend suite: 83 tests, 0 failures. Frontend: `npm run build` OK.

### 2.1 Bean Validation on every request DTO
All 19 `@RequestBody` endpoints were checked. The table lists what was missing and was added. Everything else
already had `@Valid` with `@NotBlank` / `@NotNull` / `@Size` / `@Email` / `@Min` / `@Max` / `@Digits`.

| DTO (endpoint) | Added |
|---|---|
| `RegisterRequest` (`POST /api/auth/register`) | `fullName` @Size 2–100 (also checked after trimming, so "  A  " is refused); `email` @Size ≤ 254 |
| `LoginRequest` (`POST /api/auth/login`) | `email` ≤ 254, `password` ≤ 200. The message is "Incorrect email or password.", so nothing is revealed |
| `ForgotPasswordRequest`, `ResetPasswordRequest`, `ChangePasswordRequest` | `email` ≤ 254, reset `token` ≤ 200, `currentPassword` ≤ 200 |
| `HoldRequest` (`POST /api/bookings`) | `slotIds` @Size ≤ 4 (matches the 4-slot rule) |
| `HoursRequest` / `DayHours` (`PUT /api/courts/{id}/hours`) | `payment_hold_minutes` @Min 5 / @Max 60; `open_time` / `close_time` @Pattern `HH:mm[:ss]` |
| `CourtRequest` | `sport_type` ≤ 30 (the list check stays in the service) |
| `BlockRequest` (`POST /api/slots/{id}/block`) | `reason` ≤ 40, and the controller now has `@Valid` |
| `GameRequest`, `RespondRequest` | `sport_type` ≤ 30, `skill_level` ≤ 20, `status` ≤ 10 |
| `CheckoutRequest` | `method` ≤ 30 |
| `PushController.TokenRequest` (`POST /api/push/tokens`) | had **no validation**; now `token` @NotBlank 20–512 and `device` ≤ 120, with `@Valid` |
| `PushController.UnregisterRequest` (new, `POST /api/push/tokens/unregister`) | `token` ≤ 512; a missing token is still allowed so signing out never fails |
| `AdminService.UserChange` (`PATCH /api/admin/users/{id}`) | had **no validation**; now `role` / `status` ≤ 20, with `@Valid` |
| Xendit webhook | Raw JSON from Xendit, not a DTO: callback token checked in constant time; invalid JSON → 400 (unchanged) |

Also changed: the payment time limit's field error was named `lim`, which matches no field. It is now
`payment_hold_minutes`, the JSON name. The Hours page reads the new name.

Files:
- `Dtos.java`, `BookingDtos.java`, `GameService.java`
- `PaymentController.java`, `PushController.java`, `AdminService.java`, `ReportController.java`, `BookingController.java`
- `AuthController.java`, `CourtService.java`
- `frontend/src/pages/facility/HoursSlots.jsx`
- `frontend/src/pages/auth/Register.jsx` (same length limits checked before sending)

### 2.2 Business rules in the service layer (checked, already in place)

| Rule | Where | Answer |
|---|---|---|
| No double booking | `BookingService.hold`: slot rows locked (`PESSIMISTIC_WRITE`), taken slot → | 409 |
| No booking in the past | `BookingService.hold`: started slot → | 409 "That time has already started" |
| Consecutive slots, same day, ≤ 4, ≤ 3 unpaid holds | `BookingService.hold` | 400 |
| Closing after opening; 7 days once each; slot length 30/60/90/120; hold 5–60 min | `CourtService.saveHours` | 400 |
| Rate > 0 (₱1 – ₱100,000, 2 decimals) | `CourtRequest` @DecimalMin/@DecimalMax/@Digits | 400 |
| Cancel only active bookings that haven't started | `BookingService.cancel` | 409 |
| Confirm only Pending, not expired, not over | `BookingService.confirm` | 409 |
| Block only Available slots that haven't started; unblock only Blocked | `ScheduleService` | 409 |
| Games: future start, ≤ 30 days ahead, sport/skill from the lists, full/closed/started checks | `GameService` | 400 / 409 |
| Duplicate email; duplicate court name in a facility | `AuthController`, `CourtService` | 409 |

No change was needed. The new test covers rate 0 → 400, bad time format → 400 and payment limit 99 → 400.

### 2.3 One error handler, one JSON shape
`ApiExceptionHandler` (`@RestControllerAdvice`), plus `SecurityConfig.writeError` for the 401/403 raised before a
controller runs.

**Shape:** `{ timestamp, status, error, message, path, fieldErrors }`.

**Changed:**
- `fieldErrors` is now **always present**, `{}` when there are none. Before, it was missing on non-form errors, so not every error had the same keys.
- New handler for `ConstraintViolationException` → 400 with field errors. Before, it fell through to 500.
- `server.error.include-message` was `always`; it is now `never`. Also set: `include-stacktrace=never`, `include-exception=false`, `include-binding-errors=never`. Errors raised outside the controllers (Spring's `/error`) can no longer echo internal exception text.
- **Player-facing messages no longer name server settings:**
  - Xendit key rejected → "Online payment isn't available right now. You haven't been charged." The `XENDIT_SECRET_KEY` hint goes to the server log only.
  - Online payment off → "Online payment isn't available right now…"

**Codes, all checked by `ValidationSecurityTest.errorShapeIsTheSameEverywhere`:**
- 400: validation, bad JSON, bad path variable
- 401: no or expired token
- 403: wrong role
- 404: not found, or not yours
- 405: wrong method
- 409: duplicate email, double booking, state conflicts
- 500: generic "Something went wrong on our side", logged on the server

The test asserts each response has all six keys and no "Exception", "trace" or stack frame.

Files:
- `ApiExceptionHandler.java`
- `application.properties`
- `XenditClient.java`, `PaymentService.java`
- `XenditClientTest.java`, `XenditPaymentTest.java` (new wording), `BookingFlowTest.java` and `HoursSlotsTest.java` (field name)

### 2.4 React
- **Not Found page (new):**
  - Unknown addresses used to redirect silently to the home page or dashboard. Now they show **Page not found**, with the address and a button to the dashboard (signed in) or the home page.
  - Inside a role area (`/player/…`, `/facility/…`, `/admin/…`) the page keeps the menu.
  - A signed-out visitor to an area address still goes to that area's sign-in page first.
  - Files: `frontend/src/pages/NotFound.jsx` (new), `frontend/src/App.jsx`.
- **Checked, already in place:**
  - Every page loads through `AsyncContent` / `useAsync` with skeletons, and shows the error message with "Try again" (`ErrorState`).
  - Forms show field errors from the server's `fieldErrors`.
  - Actions show success or error toasts.
  - Buttons show a busy state while saving.

### 2.5 Manual test steps (including negative tests)
1. **Register:** enter a 101-character name → "Full name must be 2 to 100 characters." Enter a name of only spaces plus one letter → same message. No account is created.
2. **Hours & Slots:**
   - Send a payment limit of 99, for example with the browser devtools → "Enter 5 to 60 minutes." under the field.
   - Set closing before opening → "Closing must be after opening (…)".
3. **Book 5 slots** (API only; the page allows 4) → 400 "You can book up to 4 slots at a time."
4. **Error shape:** open `http://localhost:8080/api/bookings/999999` with your token → 404 JSON with `fieldErrors: {}`, no stack trace.
5. **Not Found:** open `http://localhost:5173/player/nothing-here` signed in as a player → "Page not found" with the menu. Open `http://localhost:5173/abc` → plain "Page not found" with "Go to the home page".

---

## 3. Security

### 3.1 Endpoint protection (checked)
- `SecurityConfig`: only these are public:
  - `/api/auth/register`, `/login`, `/forgot-password`, `/reset-password`
  - `/api/payments/webhook` (protected by Xendit's callback token)
  - `/error`

  Every other request needs a valid JWT. Sessions are stateless. CSRF is off because tokens are sent in a header, not a cookie.
- **Role checks on the server:** every facility and admin endpoint has `@PreAuthorize`:
  - `FACILITY_ADMIN`: facilities, courts, hours, schedule, booking records, check-in, reports
  - `SYSTEM_ADMIN`: `/api/admin/**`
  - `PLAYER`: bookings, payments, games

  Endpoints without a role check are meant for any signed-in user: find courts, court details, slots, weather, notifications, profile, push.
- **Test:** a player creating a facility, a facility admin booking, a player opening booking records, and a facility admin opening the admin summary each get **403**.

### 3.2 Ownership (checked; one order fixed)
- Every lookup by id filters by the caller:
  - player bookings, payments and history: `BookingService.mine` / `lockMine`
  - facility bookings: `…getFacility().getAdmin()`
  - facilities and courts: `FacilityService.owned`, `CourtService.owned`
  - slots: `ScheduleService`
  - check-in: `CheckInService.ownedBy`
  - notifications: `findByIdAndUser`
  - games and join requests: the creator only
  - push tokens: the caller only
  - profile: always the signed-in user, from the JWT

  Another user's id answers **404**, the same as an id that doesn't exist.
- **Fixed:** `POST /api/payments/checkout` checked "online payment off" (503) *before* ownership, so it answered differently for another player's booking. Ownership is now checked first: 404 in every case. File: `PaymentService.java`.
- **Test:** `ValidationSecurityTest.ownershipAcrossUsers` checks 15 cross-user attempts:
  - another facility admin: facility, courts, schedule, report, confirm, cancel
  - another player: booking, cancel, history, verify, checkout

  The owner still has access.

### 3.3 Passwords, JWT and sign-in redirect
- **Passwords:** BCrypt (`BCryptPasswordEncoder`) with a strength rule on register, change and reset, at most 72 characters (BCrypt's limit).
- **JWT expiry:** 24 hours (`jwt.expiration-ms=86400000`). Tokens carry a version: a password change or reset, a role change or a deactivation ends every older session.
- **Fixed, JWT secret:** `application.properties` had a **default secret in the repository** (`change-me-please-…`). Anyone could have signed valid tokens on a server started without `JWT_SECRET`. The default is removed.
  - A missing or short (< 32 characters) secret now makes `JwtService` use a random 64-byte key for that run.
  - The app still starts, with a warning in the log, and sessions end on restart.
  - Test: `weakJwtSecretIsNeverUsed`.
- **Fixed, database user:** the default `DB_USER` (the real Supabase project user) is removed from the repository. It now comes only from `backend/.env`.
- **401 → right sign-in page (checked):** `api.js` fires `cc:session-ended` on a 401 with a saved token. `App.jsx` then signs out and goes to `signInFor(role)`: players to `/signin`, administrators to `/admin/signin`, with "Your session has ended. Please sign in again."

### 3.4 CORS (fixed)
- **Origins:** the allowed origin now comes from **`FRONTEND_ORIGIN`** (the older `CORS_ORIGIN` still works; default `http://localhost:5173`). Several origins can be comma-separated.
- **No wildcard:** a value containing `*` stops the server at startup with a clear message.
- **Headers:** allowed request headers were `*`; now only `Authorization` and `Content-Type` (all the frontend sends). Preflight is cached for 1 hour.
- **Test:** `corsAllowsOnlyTheFrontend`. `http://localhost:5173` gets `Access-Control-Allow-Origin`; `https://evil.example` gets 403 and no header.
- **Files:** `SecurityConfig.java`, `application.properties`.

### 3.5 Secrets only in environment variables
- **Scan:** the working tree and the whole git history were scanned for the real keys:
  - Xendit, Firebase web key and private key
  - OpenWeatherMap, JWT secret and database password

  **None found.** The only `xnd_development_…` strings are fake test values in `XenditClientTest`. `.env` files were never committed.
- **React:** no secret keys. The only `VITE_` values are the Firebase web settings, which are public by design: every visitor's browser receives them.
- **Added:**
  - `backend/.env.example` and `frontend/.env.example` (names only, with comments). Settings that have a default are commented out, so copying the file doesn't override them with empty values.
  - `.gitignore`: `!.env.example`, so both are committed while `.env` stays ignored (checked with `git check-ignore`).
- **Removed from the repository:** the default JWT secret and the default `DB_USER` (3.3).

### 3.6 Responses are DTOs (checked)
- No controller returns an entity: they return records (`*Dto`), `Map` status objects or nothing. No DTO embeds an entity.
- **Test:** `responsesExposeNoInternals`. `/api/auth/me`, `/api/users/me` and `/api/admin/users` contain no "password", "token_version" or BCrypt hash.

### 3.7 Not changed, and why
- **No sign-in attempt limit:** it isn't in the SRS and would be new behaviour. BCrypt makes each guess slow, and the reset email has a 60-second cooldown per account.
- **`npm audit`** (9 advisories): every fix needs a major upgrade (react-router 7, vite 8). They affect the dev server or server-side rendering, which CourtConnect doesn't use. Listed in 1.3.
- **Real keys pasted into chat:** during setup, keys were shared in a chat session, though never in the repository. Rotate the Supabase password, `JWT_SECRET` and the Firebase service-account key if that chat could be seen by others.

### 3.8 Manual test steps (including negative tests)
1. **401:** sign in as a player. In devtools, set `localStorage.cc_token` to `x` and reload any page → "Your session has ended. Please sign in again." on `/signin`. Do the same as an administrator → `/admin/signin`.
2. **403:** with a player's token, `GET http://localhost:8080/api/admin/users` → 403 JSON "You don't have permission to do that."
3. **Ownership:**
   - As player A, note a booking id.
   - As player B, open `http://localhost:5173/player/bookings/<id>/confirmed` → "Can't load this booking" (404).
   - The API answers 404 too.
4. **CORS:** in a page on another origin (for example `https://example.com`), run `fetch('http://localhost:8080/api/auth/me')` → blocked by CORS. From `http://localhost:5173` it works.
5. **Wildcard refused:** set `FRONTEND_ORIGIN=*` in `backend/.env` → the backend doesn't start and says why. Remove the line afterwards.
6. **JWT secret:**
   - Remove `JWT_SECRET` from `backend/.env` → the backend starts, with a warning in the log.
   - Sign in, restart the backend → you are signed out.
   - Put the secret back.
7. **`.env.example`:** `git status` lists `backend/.env.example` and `frontend/.env.example`, but never `.env`.

---

## 4. Data integrity

### 4.1 Entity and database constraints
- **Already in place (checked):**
  - `app_user.email`: unique, not null; the app always stores it lower-case.
  - `booking.qr_code` (the booking code): unique, not null.
  - `time_slot`: unique `(court_id, slot_date, start_time)`, so one slot per court, date and start time.
  - `ck_time_slot_holder`: a slot is PENDING or BOOKED exactly when it has a booking.
  - `court_hours`: unique `(court_id, day_of_week)`.
  - `payment.provider_reference` (the Xendit invoice id): unique.
  - Every required field is `nullable=false`.
  - Text lengths match the request validation from section 2, e.g. facility name 100, court name 60.
- **Added:**
  - `User`: lengths `full_name` 100, `email` 254, `password_hash` 100 (BCrypt hashes are 60 characters), `role` 20. These were `varchar(255)` before, wider than validation allows.
  - Database check constraints (`@Check`), so the rules hold even if application code is bypassed:

    | Constraint | Rule |
    |---|---|
    | `ck_court_values` | `rental_rate > 0`, `slot_minutes` in 30/60/90/120, `payment_hold_minutes` 5–60 |
    | `ck_booking_values` | `total_fee >= 0`, `hours > 0`, `end_time <> start_time` |
    | `ck_payment_amount` | `amount > 0` |
    | `ck_court_hours_day` | `day_of_week` 0–6 |
    | `ck_time_slot_times` | `end_time <> start_time` |
- **`docs/sql/hardening.sql`:** Hibernate's `ddl-auto=update` creates these only on **new** tables. Run the script once on an existing database (Supabase SQL editor or `psql -f`).
  - It changes the `app_user` lengths and adds the checks under the same names.
  - It also adds status-value checks (`booking`, `time_slot`, `payment`, `app_user.role`), a unique index on `lower(email)`, the unique constraints if they are missing, and the indexes behind the paged lists.
  - It is safe to run twice and deletes nothing. Checks are added `NOT VALID` and then validated. If an old row breaks a rule, the script prints a NOTICE instead of failing; queries to find such rows are at the end of the file.
  - It also warns if any foreign key into `booking`, `payment` or `time_slot` is `ON DELETE CASCADE`.

### 4.2 `@Transactional` on multi-step operations (checked, already in place)
Each of these runs in one transaction: everything is saved, or nothing is.

| Operation | Method |
|---|---|
| Booking | `BookingService.hold`: locks the slots, creates the booking, marks the slots PENDING |
| Cancel | `cancelMine`, `cancelForFacility`: releases the slots, marks the payment REFUND_DUE |
| Expire | `expireIfOverdue` |
| Facility confirm | `confirmForFacility` |
| Payment confirm | `PaymentService.verify`, `webhook`, then `BookingService.confirmPaid` |
| Payment start and abandon | `startCheckout`, `abandon` |
| Refund | `BookingService.markRefunded` |
| Check-in | `CheckInService.checkIn` |
| Schedule | `ScheduleService.block`, `unblock` |
| Courts and hours | `CourtService.create`, `update`, `saveHours`, `remove` |
| Slot generation | `SlotGenerator.regenerate`; the nightly top-up runs one `TransactionTemplate` per court, so one bad court can't roll back the others |

### 4.3 Deleting never removes booking or payment history (checked)
- **Courts:** `DELETE /api/courts/{id}` is a **soft delete** (`court.removed = true`). The court disappears from Find Courts and the facility's lists, but every booking, payment and the court name in history stay.
  - It is **refused (409)** while the court has upcoming Pending or Confirmed bookings: "cancel them first".
- **Facilities:** there is no delete endpoint.
- **Other relations:** no relation uses `cascade = REMOVE` or `orphanRemoval`. Foreign keys are Hibernate's default (no action), so the database itself refuses to delete a court, booking or user that history points to.
- **Test:** `DataIntegrityTest.removingACourtKeepsHistory`.

### 4.4 Pagination of growing lists (added)

| Endpoint | Page used by | Order |
|---|---|---|
| `GET /api/bookings/mine?view=current\|previous\|all` | My bookings | current: soonest first; previous: newest first |
| `GET /api/facility-bookings?…filters…` | Booking records | as before |
| `GET /api/payments/mine` | Payments | newest first |
| `GET /api/notifications?unread=true\|false` | Notifications | newest first |

- **Parameters:** `page` (0-based, default 0) and `size` (default 20, **max 100**).
- **400 for:** `page < 0`, `size` outside 1–100, or an unknown `view`. The response uses the usual error shape, with `fieldErrors.page` or `fieldErrors.size`. A page past the end returns an empty `items` list, not an error.
- **Response:** `{ items, page, size, total_items, total_pages }`, plus totals over **every** match, not just the shown page:
  - My bookings: `current_count`, `previous_count` (the tab labels)
  - Booking records: `paid_total`, `refund_due_total`, `refund_due_count`
  - Payments: `paid_total`, `paid_count`, `failed_count`, `pending_count`
- **Database paging:** bookings, payments and notifications are paged in the database (`Pageable` with a count query; `totalsByStatus` is a single `group by`). Booking records keep their existing filter code and are sliced afterwards. The list is limited to one facility admin's own facilities.
- **React:** a new `Pagination` component (Previous / Next, "1–20 of 57 · page 1 of 3", hidden when everything fits on one page) on My bookings, Booking records, Payments and Notifications.
  - Changing a tab or filter goes back to page 1.
  - Cancel, refund and confirm reload the current page.
  - Summary widgets (Home, facility dashboard, check-in "today") ask for just the first page they need.

### 4.5 Duplicate submissions and confirmations
- **Idempotent payment start (added):** pressing Pay again while the previous Xendit checkout is still open now returns the **same** checkout URL. This covers a double click, the back button and a second tab. It no longer expires the open invoice and creates a new one.
  - A new checkout is made only after the old one failed, expired or was abandoned.
  - Separately, a webhook or return that has already been processed doesn't confirm twice (unique `provider_reference`; `confirmPaid` ignores a booking that is already Confirmed).
- **Buttons (checked; one gap fixed):** every button that sends a request uses `busy` (spinner plus `disabled`) or is disabled while sending. This covers:
  - sign in, register and reset
  - booking (CourtDetails) and Pay (Checkout)
  - cancel, confirm and refund
  - courts, hours, schedule and check-in
  - games: post, join, approve, decline, close
  - profile and password
  - **Fixed:** Notifications "Mark read" / "Mark all as read" could be clicked repeatedly while sending. They now go busy, one request at a time.
- **Confirmations (checked):** every delete or cancel asks first with a `ConfirmDialog`:
  - cancel booking (player and facility), refund, confirm booking
  - remove court, block/unblock slots, change hours
  - decline a join request, close a game
  - change a user's role or status (admin)

### 4.6 Files
- **Backend:**
  - New: `Paging.java`
  - Changed: `BookingRepository`, `BookingService`, `BookingController`, `PaymentRepository`, `PaymentService`, `PaymentController`, `NotificationRepository`, `NotificationService`, `NotificationController`; entities `User`, `Court`, `Booking`, `Payment`, `CourtHours`, `TimeSlot`
- **Frontend:**
  - New: `components/Pagination.jsx`
  - Changed: services `bookingService`, `facilityBookingService`, `paymentService`, `notificationService`; pages `MyBookings`, `BookingRecords`, `Payments`, `Notifications`, `PlayerHome`, `CheckIn`, `FacilityDashboard`
- **Docs:** `docs/sql/hardening.sql`, this section.
- **Tests:**
  - New: `DataIntegrityTest` (3 tests), `TestPages` (helper)
  - Updated for the paged response shape: the other test classes
  - `XenditPaymentTest`: now checks the idempotent checkout

### 4.7 Tests
- **Backend:** `mvnw test` runs **86 tests, 0 failures**. `DataIntegrityTest`:
  - `growingListsArePaged`: page shape, order, tab counts, size/page limits, totals, unread filter
  - `databaseConstraints`: a rental rate of 0, a duplicate email and a 101-character name are rejected by the database
  - `removingACourtKeepsHistory`
- **Frontend:** `npm run build` passes.
- **Not run:** `hardening.sql` hasn't been run here (no local PostgreSQL). Run it on a copy of the database first.

### 4.8 Manual test steps (including negative tests)
1. **Paging:**
   - Make more than 10 bookings as a player (or lower `PAGE_SIZE` in `MyBookings.jsx`).
   - My bookings shows 10, with "1–10 of N · page 1 of 2". Next shows the rest. Switching tabs goes back to page 1, and the tab counts stay right.
2. **Paging limits:**
   - `GET /api/bookings/mine?size=101` → 400 "size must be 1 to 100."
   - `?page=-1` → 400.
   - `?view=someday` → 400.
   - `?page=99` → 200 with an empty `items` list.
3. **Totals:** on Payments and Booking records, the summary totals don't change when you go to page 2.
4. **Idempotent pay:**
   - On Checkout, press Pay and close the Xendit tab without paying.
   - Press Pay again: the same Xendit page opens, and Payments shows one Pending attempt, not two.
   - Choose "cancel payment" or come back from Xendit without paying, then press Pay: a new attempt.
5. **Double click:** double-click Book, Pay, Cancel or Mark all as read. Only one request is sent: the button shows a spinner and is disabled.
6. **Confirmations:** remove a court, cancel a booking, block a slot, decline a request. Each asks first; Cancel/Keep leaves everything as it was.
7. **Delete keeps history:**
   - Remove a court with an upcoming booking → "can't be removed" (409).
   - Cancel the booking, then remove the court → it disappears from Find Courts.
   - The player's previous bookings and payments still show the court name.
8. **Database rule:** in the SQL editor, `update court set rental_rate = 0 where id = …;` → error `ck_court_values`. Run this after `hardening.sql` on an existing database.

---

## 5. External integrations

Every outside service the **backend** calls has a connect and a read timeout set in `application.properties`. None of them can crash a request or make it hang: each failure becomes a clear message or a fallback.

### 5.1 Summary

| System | Purpose | Timeouts (connect / read) | When it is down, slow or answers an error | How tested |
|---|---|---|---|---|
| **Xendit** (Invoice API) | Online payment for bookings: create, check and close checkouts | 5 s / 10 s<br>`app.xendit.connect-timeout-ms`, `read-timeout-ms` | **502**: "Online payment is unavailable right now. Try again later or ask the facility to confirm your booking. You haven't been charged." No payment is recorded. The booking stays held until its deadline, and the facility can still confirm it. Without a key, the same message (503) appears, and Checkout shows "Waiting for the facility". Webhook: a failed re-check answers 502, so Xendit retries. | `IntegrationResilienceTest.xenditSlowDownOrGarbageGivesThePaymentMessage`: timeout, HTML body, empty body, 503, nothing listening. `XenditClientTest` (401, 400). `XenditPaymentTest` (no key) |
| **OpenWeatherMap** (5-day forecast) | Weather for outdoor courts | 5 s / 10 s<br>`app.weather.connect-timeout-ms`, `read-timeout-ms` | Status `UNAVAILABLE`, page shows "Forecast unavailable right now. Check a weather app before you go." Booking works as normal. A failure is remembered for 1 minute (no hammering); forecasts are cached for 30 minutes. No key: `NOT_CONFIGURED`, same message. | `IntegrationResilienceTest.weatherSlowDownOrGarbageIsForecastUnavailable`; `WeatherServiceTest` (401, no key); `WeatherApiTest` |
| **OpenStreetMap Nominatim** | Facility address → map position | 5 s / 10 s<br>`app.geocoding.connect-timeout-ms`, `read-timeout-ms` | The facility is still saved, with an **approximate location**: the city centre, or Cebu City if even that fails (`geocoded = false`; pages say the location is approximate). After a failure, lookups are skipped for 60 s (`app.geocoding.pause-after-outage-ms`), so one save never waits for two timeouts. Policy: 1 request per second, results cached. | `IntegrationResilienceTest.geocodingFailureMeansApproximateLocationWithoutWaitingTwice`; `GeocoderTest` (503, nothing listening); `FacilityCourtTest` (approximate location) |
| **Gmail SMTP** | Password reset email | 5 s connect, 10 s read and write<br>`spring.mail.properties.mail.smtp.*timeout` | "Forgot password" always answers at once with its generic message ("If an account exists for that email, we've sent a link…"). The email is sent **in the background after the token is saved**, so Gmail being slow or down never holds up the page. The response time also doesn't reveal whether the account exists. A failure is logged and the user can ask again after 60 s. No `MAIL_HOST` (local dev): the link is printed in the console. | `IntegrationResilienceTest.resetEmailFailureIsLoggedWithoutTheLink`; `AccountRegressionTest` (generic answer, cooldown) |
| **Firebase Cloud Messaging** (also checked) | Push notifications | 5 s / 10 s<br>`app.push.connect-timeout-ms`, `read-timeout-ms` | Best effort, in the background, after the in-app notification is saved. A failure is only logged. Without `FIREBASE_CREDENTIALS`, push is off and in-app notifications still work. | `NotificationPushTest` |

**Called from the browser, not the backend:**
- OpenStreetMap map tiles (Leaflet) and the OpenWeather icons. If they fail, the map area or icon is blank, and the text forecast and address still show.
- Firebase web messaging uses the public web config.

**Not changed:**
- Xendit's own checkout page: if it is down, the player comes back to Checkout. The booking is still held until its deadline.

### 5.2 Changes
- **Timeouts in `application.properties`:** they were hard-coded in each client and inconsistent (Xendit 10 s / 20 s, Nominatim 8 s / 10 s, OpenWeatherMap 6 s / 8 s, SMTP 10 s / 10 s; Firebase had none). Now every service is 5 s / 10 s, and each can be changed separately. Firebase timeouts are now set through `FirebaseOptions`.
- **New `Outbound.java`:** builds the timed request factory and writes one log line per failure:
  ```
  External call failed: service=Xendit op=get-invoice status=timeout duration=10004ms
  External call failed: service=OpenWeatherMap op=forecast status=HTTP 401 duration=212ms detail=key rejected or not active yet
  External call failed: service=Nominatim op=search status=connection refused duration=3ms
  External call failed: service=SMTP op=send-reset-email status=MailAuthenticationException duration=1412ms to=a***@gmail.com
  ```
  `status` is the HTTP code, or one of: timeout, connection refused, unknown host, invalid response.
- **Never logged:**
  - URLs: OpenWeatherMap's URL contains the key
  - headers: Xendit's contain the key
  - exception messages: they can contain the URL
  - facility addresses and reset links
  - full email addresses: masked as `a***@gmail.com`
- **Bad answers handled:** a `200` with an empty, HTML or non-JSON body used to throw an unhandled `NullPointerException` or conversion error, which became a 500. Now:
  - Xendit: the payment message (502)
  - weather: "Forecast unavailable"
  - Nominatim: the approximate location. Coordinates missing or out of range count as a failed lookup, not "found at 0, 0".
- **Payment message:** Xendit used to give five different messages, one of which passed Xendit's raw error text to players. Now there is one message: "Online payment is unavailable right now. Try again later or ask the facility…". Xendit's error code and text go to the log instead. The Checkout page's "payment off" card uses the same wording.
- **Weather message:** now "Forecast unavailable right now. Check a weather app before you go." It was "Weather forecast isn't available right now…". The React fallback uses the same wording.
- **Reset email:**
  - Sent in the background after commit; it used to be sent inside the request.
  - If sending failed, the **reset link was printed in the log**. That link works as a password, so now only the error is logged.
- **Keys (checked):** every key comes only from environment variables or `backend/.env`: `XENDIT_SECRET_KEY`, `XENDIT_CALLBACK_TOKEN`, `OPENWEATHER_API_KEY`, `MAIL_PASSWORD`, `FIREBASE_CREDENTIALS` (path to a file outside the project). All of them are used only by the backend.
  - The React app gets no secret keys. Its only `VITE_` values are the public Firebase web config, and weather comes through `/api/weather`.
  - The startup log mentions only *whether* each key is set.
  - Section 3.5 covers the repository and history scan.

### 5.3 Files
- **Backend:**
  - New: `Outbound.java`
  - Changed: `XenditClient`, `PaymentService` (messages), `WeatherService`, `Geocoder`, `ResetLinkSender`, `PushSender`, `application.properties`
- **Frontend:** `WeatherCard.jsx` (fallback wording), `Checkout.jsx` ("payment off" wording)
- **Tests:**
  - New: `IntegrationResilienceTest` (4 tests)
  - Updated messages: `XenditClientTest`, `XenditPaymentTest`, `WeatherServiceTest`, `WeatherApiTest`
- **Result:** `mvnw test` runs **90 tests, 0 failures**; `npm run build` passes.

### 5.4 Manual test steps (including negative tests)
1. **Xendit down:**
   - In `backend/.env`, set `XENDIT_SECRET_KEY=xnd_development_wrong` and restart. Book a slot and press Pay → "Online payment is unavailable right now. Try again later or ask the facility…". Payments shows no new attempt, and the booking is still Pending.
   - The log shows `service=Xendit op=create-invoice status=HTTP 401 … (key rejected: check XENDIT_SECRET_KEY)` and not the key itself.
2. **Xendit slow:** set `app.xendit.read-timeout-ms=1` (or turn off Wi-Fi) and press Pay → the same message within a few seconds, not a spinner forever. The log shows `status=timeout` or `unknown host`.
3. **No Xendit key:** remove `XENDIT_SECRET_KEY` → Checkout shows "Waiting for the facility · Online payment is unavailable right now. Try again later or ask the facility." The facility admin can confirm the booking.
4. **Weather:**
   - Set `OPENWEATHER_API_KEY=wrong` and open an outdoor court → "Forecast unavailable right now. Check a weather app before you go." Booking still works.
   - The log has `service=OpenWeatherMap … status=HTTP 401` and no `appid=`.
   - An indoor court still says the weather won't affect the game.
5. **Nominatim down:**
   - Set `GEOCODING_URL=http://127.0.0.1:1` and add a facility → saved straight away, with an approximate location (city centre) shown as approximate.
   - The log shows one `service=Nominatim … status=connection refused`, not one per lookup.
6. **Gmail down:**
   - Set `MAIL_PASSWORD=wrong` and use Forgot password → the generic "If an account exists…" message appears at once.
   - The log shows `service=SMTP op=send-reset-email status=MailAuthenticationException … to=a***@…`, and **no** reset link.
   - Asking again within 60 s sends nothing, and the answer is the same.
7. **Unknown email:** Forgot password with an email that has no account → the same message, just as fast.

---

## 6. Automated tests

**Run:** `cd backend` then `./mvnw test` (Windows: `.\mvnw.cmd test`).
- No environment variables are needed.
- An in-memory H2 database is used (PostgreSQL mode), never Supabase.
- No outside service is called. See README, "How to run the backend tests".

**Result:** **21 classes, 100 tests, 0 failures, 0 errors** (`BUILD SUCCESS`).
- The concurrent double-booking test was also run 3 extra times on its own; it passed every time.
- No test found a bug in this branch, so no application code changed.

**Tools:**
- JUnit 5, Spring Boot Test (`@SpringBootTest`) and MockMvc. Every request goes through the real security filter, validation, controllers, services and database.
- Mockito `@MockBean` for the geocoder and, in some classes, the Xendit client.
- A local stand-in HTTP server for outside services.

### 6.1 Core booking feature: `CoreBookingFeatureTest` (new, 10 tests)
Xendit and OpenWeatherMap are switched **on** in this class, with test key values and 500 ms timeouts. Both point to a local stand-in server that answers **503** or answers too slowly (after 3 s), so the real clients, timeouts and error handling run.

| # | Requirement | Test | What it checks | Result |
|---|---|---|---|---|
| 1 | Valid request | `bookingAnAvailableSlotIsCreated` | `POST /api/bookings` on a free slot → **201**: status PENDING, a `CC-…` reference and the server-computed fee. The slot becomes PENDING (held), and the booking shows in My bookings. | Pass |
| 2 | Invalid request | `invalidBookingRequestIs400WithFieldErrors` | Empty body → **400** with `fieldErrors.courtId` "Choose a court." and `fieldErrors.slotIds` "Pick at least one time slot.". Five slots → 400 "You can book up to 4 slots at a time.". Malformed JSON → 400. Nothing is booked. | Pass |
| 3 | Unauthenticated | `bookingWithoutSigningInIs401` | No token → **401** "Sign in to continue.". A forged token → 401. Checkout without a token → 401. The slot stays AVAILABLE. | Pass |
| 4 | Another user's record | `anotherUsersBookingAndPaymentAreNotFound` | Another player: view, history, cancel, checkout and verify payment all → **404**. Another facility's admin confirming → 404. The other player's payment list is empty, and the booking is untouched. | Pass |
| 5 | External failure: Xendit | `xenditDownOrSlowGivesAClearErrorAndNoCharge` | Xendit 503, then Xendit too slow → **502** "Online payment is unavailable right now. Try again later or ask the facility…", returned in under 2 s (the timeout works). No payment is recorded. The booking and slot stay held (PENDING), and the rest of the API keeps working. | Pass |
| 5b | External failure: OpenWeatherMap | `weatherDownOrSlowIsForecastUnavailableAndBookingStillWorks` | Weather 503, then too slow → **200** with status `UNAVAILABLE` and "Forecast unavailable…", no 500. Booking the outdoor court still works. | Pass |
| 6 | Double booking | `doubleBookingIs409` | A second player booking a held slot → **409** "Sorry, the … slot was just taken or isn't available…". Booking it again yourself → 409. | Pass |
| 6b | Double booking at the same moment | `simultaneousBookingsOfTheSameSlotGiveExactlyOneBooking` | Two players press Book on the same free slot in parallel threads → exactly one **201** and one **409**, thanks to the row lock on the slots and the unique slot constraint. | Pass |
| 7 | Cancel rules | `cancelRules` | Own upcoming booking → 200 CANCELLED, and the slot is AVAILABLE again; another player can then book it. Cancelling twice → **409** "already cancelled". A booking that has already started → 409 "already started", for the player and the facility. The facility can cancel an upcoming booking at its own court. | Pass |
| 8 | Role check | `playersCantUseFacilityAdminEndpointsAndAdminsCantBook` | Player calls booking records, confirm, facility cancel or block slot → **403**. A facility admin calling `POST /api/bookings` → 403. The booking is unchanged; the facility admin can then confirm it (200 CONFIRMED). | Pass |

### 6.2 Other booking and payment tests (already there, still passing)

| Class | Tests | What they check | Result |
|---|---|---|---|
| `BookingFlowTest` | `fullBookingFlow`, `onlyOnePlayerGetsASlot` | Search → slots → book → confirm → My bookings end to end; one slot, one winner | Pass |
| `BookingRulesTest` | `doubleBookingIsRefusedWithAClearMessage`, `selectionRules`, `slotThatAlreadyStartedCannotBeBooked`, `feeIsRateTimesHoursComputedByTheServer`, `unpaidLimitRolesAndPrivacy`, `databaseRefusesAHeldSlotWithoutABooking`, `paymentConfigSaysOnlinePaymentIsOff` | Consecutive slots on one court only, at most 4; past slots refused; the fee is never taken from the client; at most 3 unpaid holds; database check on slot holders | Pass |
| `BookingHistoryCancelTest` | `playerCancelsEligibleBookingAndTheSlotIsFreedForOthers`, `bookingsThatArentEligibleCantBeCancelled`, `historyKeepsCurrentAndPreviousBookingsAndIsPrivate`, `facilityRecordsShowOnlyOwnFacilitiesWithSearchAndStatusFilter` | Cancel and free the slot; ineligible cancels → 409; history is private; records are limited to the admin's own facilities | Pass |
| `FacilityReviewTest` | `facilityConfirmsAPendingBooking`, `cannotConfirmExpiredOrCancelled`, `facilityCancelsPendingAndConfirmedBookings`, `blockAndUnblockWithAReason`, `autoReleaseOnlyExpiresOverdueHolds` | Facility confirm, cancel, block/unblock; holds expire only after their deadline | Pass |
| `XenditPaymentTest` | `checkoutThenPaidOnReturn`, `wrongAmountIsNotConfirmed`, `expiredCheckoutFailsAndBookingExpiresAtItsDeadline`, `backWithoutPayingClosesCheckoutAsFailed`, `callbackIsVerifiedWithTokenAndApi`, `paidJustAfterExpiryStillConfirmsWhenSlotIsFree`, `cancelledPaidBookingIsRefundDueUntilFacilityMarksItRefunded`, `facilityCancellingPaidBookingAlsoOwesRefund`, `unpaidCancelledBookingShowsNoPayment`, `othersCannotSeeOrPayMyBooking`, `withoutKeyOnlinePaymentIsOffAndFacilityConfirms` | Online payment with Xendit mocked: paid, wrong amount, expired, abandoned, webhook token, idempotent checkout, refunds, privacy, no key | Pass |
| `XenditClientTest` | `createsInvoiceWithGcashMayaAndCards`, `readsPaidInvoiceAndExpires`, `errorsBecomeFriendlyMessages` | The real Xendit client against a stand-in: request format, Basic auth, parsing; 401/400 → the payment message with no key in it | Pass |
| `IntegrationResilienceTest` | `xenditSlowDownOrGarbageGivesThePaymentMessage`, `weatherSlowDownOrGarbageIsForecastUnavailable`, `geocodingFailureMeansApproximateLocationWithoutWaitingTwice`, `resetEmailFailureIsLoggedWithoutTheLink` | Each outside service slow, down or returning garbage: fallback message, timeout respected, safe log line (section 5) | Pass |
| `CheckInTest` | `checksInOnceInsideTheWindow`, `refusesWrongStatusDayOrTime`, `verifiesCodesOnlyAtOwnFacility` | QR check-in once, only within the window, only at the admin's own facility | Pass |
| `DataIntegrityTest` | `growingListsArePaged`, `databaseConstraints`, `removingACourtKeepsHistory` | Pagination limits and totals; database checks; court soft delete keeps history (section 4) | Pass |
| `ValidationSecurityTest` | `requestBodiesAreValidated`, `errorShapeIsTheSameEverywhere`, `ownershipAcrossUsers`, `corsAllowsOnlyTheFrontend`, `weakJwtSecretIsNeverUsed`, `responsesExposeNoInternals` | Validation, error shape, 15 cross-user attempts, CORS, JWT secret, no internals in responses (sections 2–3) | Pass |

### 6.3 Rest of the suite (still passing)

| Class | Tests | Area |
|---|---|---|
| `AccountRegressionTest` | 5 | Registration, sign-in per role, profile, change password, forgot/reset password |
| `AdminReportTest` | 3 | System admin users, roles and activation; reports; booking history |
| `FacilityCourtTest` | 7 | Facilities and courts: validation, ownership, geocoding and approximate locations |
| `HoursSlotsTest` | 8 | Opening hours, slot generation, half-hours, nightly top-up, owner only |
| `GameTest` | 3 | Open games: post, join, approve, decline, full, close |
| `NotificationPushTest` | 4 | Notifications and push after commit, reminders, device tokens |
| `WeatherServiceTest`, `WeatherApiTest` | 5 + 1 | Forecast block picking, caching, indoor/past/too far, no key or key rejected |
| `GeocoderTest` | 4 | Nominatim policy headers, caching, 1 request per second, outages |
| `PaymentColumnsMigrationTest` | 2 | Old payment columns renamed without losing data |

### 6.4 Files
- **New:** `backend/src/test/java/com/courtconnect/CoreBookingFeatureTest.java`
- **Changed:** `README.md` (section "How to run the backend tests") and this section.
