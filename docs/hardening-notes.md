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
