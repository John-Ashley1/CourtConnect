# CourtConnect

A sports court time-slot booking and player-finder system built with React, Spring Boot, and Supabase (PostgreSQL).

This version includes:
- sign in and registration, profiles and password management
- facility and court management, opening hours and time slots
- court booking with double-booking protection, cancellations and booking records
- online payment with Xendit (test mode) and QR check-in
- a map of courts (OpenStreetMap), weather for outdoor courts (OpenWeatherMap) and open games
- in-app and push notifications, reports and system administration

## Tech stack
- **Frontend:** React (Vite)
- **Backend:** Spring Boot 3.3, Spring Security, JWT
- **Database:** Supabase (PostgreSQL)

## Project structure
```
CourtConnect/
├── frontend/   React app
├── backend/    Spring Boot API
└── docs/       ERD.md, sql/ (schema changes), hardening-notes.md
```

## Requirements
- Java 21 (JDK)
- Node.js 18 or newer
- A Supabase project

## 1. Set up the database
1. Open your Supabase project, go to **SQL Editor > New query**.
2. Tables are created and updated automatically when the backend starts.
   - To create them by hand instead, run `docs/sql/increment-2.sql`, `docs/sql/increment-3.sql` and `docs/sql/final.sql` in the SQL editor.
   - On a database created **before** the hardening phase, also run `docs/sql/hardening.sql` once. It adds the newer check constraints and indexes, deletes nothing, and is safe to run twice.
3. Click **Connect** and copy the **Session pooler** details (host, port, user).

## 2. Run the backend
1. In the `backend` folder, copy `.env.example` to `.env`. Git ignores `.env`; never commit it.
2. Fill in at least the required values:

   ```properties
   DB_URL=jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require
   DB_USER=postgres.<project-ref>
   DB_PASSWORD=<your-database-password>
   JWT_SECRET=<a-long-random-secret-of-32-or-more-characters>
   ```

3. Start the server:

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

The backend runs on http://localhost:8080. The same names can also be set as environment variables instead of using `.env`.

**Optional settings.** Each can be left empty: the feature then says it isn't available right now, and the rest of the app keeps working.

| Variable | What it does |
| --- | --- |
| `XENDIT_SECRET_KEY` | Xendit **test** secret key (`xnd_development_…`) from dashboard.xendit.co → Settings → API keys, with Money-in write access. Without it, online payment is off and facility administrators confirm bookings. |
| `XENDIT_CALLBACK_TOKEN` | Only needed when Xendit can reach the backend (deployed or through ngrok): the webhook verification token from Xendit's dashboard → Settings → Webhooks, for `<backend>/api/payments/webhook`. Locally, a payment is checked with Xendit when the player returns from the checkout page. |
| `OPENWEATHER_API_KEY` | OpenWeatherMap key for forecasts on outdoor courts. New keys can take up to about 2 hours to start working. |
| `MAIL_HOST`, `MAIL_USERNAME`, `MAIL_PASSWORD` | Gmail SMTP for password reset emails (`smtp.gmail.com`, your Gmail address, a 16-character App Password). Without them, the reset link is printed in the backend console. |
| `FIREBASE_CREDENTIALS` | Path to the Firebase service-account JSON for push notifications. Keep that file **outside** the project folder. |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | The first system administrator, created on startup if that email doesn't exist yet. |
| `FRONTEND_ORIGIN`, `FRONTEND_URL` | The frontend's address, for CORS and for links in emails and payment returns. Default `http://localhost:5173`. |
| `APP_TIMEZONE` | Time zone of slot dates and times. Default `Asia/Manila`. |

All keys are read by the backend only; the React app never receives them. Timeouts for each outside service are in `backend/src/main/resources/application.properties` (5 s connect, 10 s read).

**Xendit test payments:** with a `xnd_development_…` key, Pay opens Xendit's test checkout page (GCash, Maya or card). Complete or cancel the payment there to try both paths; no real money moves.

## How to run the backend tests
From the `backend` folder:

```powershell
.\mvnw.cmd test        # Windows (PowerShell / cmd)
./mvnw test            # macOS, Linux, Git Bash
```

Run a single class or test:

```powershell
.\mvnw.cmd test -Dtest=CoreBookingFeatureTest
.\mvnw.cmd test "-Dtest=CoreBookingFeatureTest#doubleBookingIs409"
```

Results: the console ends with `Tests run: …, Failures: 0, Errors: 0` and `BUILD SUCCESS`; details per class are in `backend/target/surefire-reports/`.

**What you need**
- Java 21. Maven isn't needed: `mvnw` downloads it the first time (internet needed once).
- **No environment variables.** The tests use their own settings in `backend/src/test/resources/application.properties`, which override `application.properties` and `backend/.env`:
  - a fixed test JWT secret
  - no mail server
  - Xendit, OpenWeatherMap and Firebase switched off by default
- **Nothing outside the computer is called:**
  - Xendit, OpenWeatherMap and OpenStreetMap Nominatim are replaced by mocks or by a small local stand-in server started by the test itself (`com.sun.net.httpserver.HttpServer` on `127.0.0.1`).
  - That stand-in can be made slow or broken to test timeouts and errors.
  - No real keys are needed or used.

**Test database setup**
- Nothing to set up. Every test run uses a fresh **in-memory H2 database** in PostgreSQL mode: `jdbc:h2:mem:…;MODE=PostgreSQL`.
- The tables are created from the entities at start (`ddl-auto=create-drop`) and thrown away at the end.
- The tests **never connect to Supabase**, so `DB_URL`, `DB_USER` and `DB_PASSWORD` can stay unset, and no real data is touched.
- Each test creates its own users, facility and courts with random names, so tests don't depend on each other or on run order.

**What is covered**
- 21 classes, 100 tests: booking, double booking (including two players at the same moment), cancel rules, expiry, payments with Xendit, QR check-in, roles and ownership, validation, pagination, database constraints, and outside services failing.
- The list of every test is in [docs/hardening-notes.md](docs/hardening-notes.md), section 6.

## 3. Run the frontend
```powershell
cd frontend
npm install
npm run dev
```

Open http://localhost:5173. The frontend reaches the API through Vite's `/api` proxy.

Push notifications (optional): copy `frontend/.env.example` to `frontend/.env` and fill in the Firebase web app settings (`VITE_FIREBASE_*`). Without them, push isn't available and in-app notifications still work.

## API
- `POST /api/auth/register` with `{fullName, email, password}`. Creates a PLAYER and returns `{token, user}`.
- `POST /api/auth/login` with `{email, password}`. Returns `{token, user}`.
- `GET /api/auth/me`. Requires the header `Authorization: Bearer <token>`.
- Profile (Increment 2): `GET/PUT /api/users/me`, `POST /api/users/me/password`, `POST /api/auth/forgot-password`, `POST /api/auth/reset-password`.

Increment 3 (JSON uses snake_case; dates `YYYY-MM-DD`, times `HH:mm:ss`):

| Who | Endpoint | Purpose |
| --- | --- | --- |
| Facility admin | `GET /api/facilities/mine`, `POST /api/facilities`, `PUT /api/facilities/{id}` | Register and edit facilities; the address is geocoded (FR-007, FR-010) |
| Facility admin | `GET /api/courts/mine`, `POST /api/facilities/{id}/courts`, `PUT /api/courts/{id}`, `DELETE /api/courts/{id}` | Add, edit and remove courts (FR-008, FR-009) |
| Facility admin | `PUT /api/courts/{id}/hours` | Weekly hours, slot length and payment time limit; regenerates slots (FR-011, FR-013) |
| Facility admin | `GET /api/facilities/{id}/schedule?date=`, `POST /api/slots/{id}/block`, `POST /api/slots/{id}/unblock` | Schedule, block and unblock slots (FR-014, FR-020) |
| Facility admin | `GET /api/facility-bookings?q=&status=&facilityId=&period=`, `POST /api/facility-bookings/{id}/cancel` | Booking records and cancellation (FR-018, FR-059, FR-060) |
| Any signed-in user | `GET /api/courts?sport=&date=&maxKm=&sort=&lat=&lng=`, `GET /api/courts/{id}`, `GET /api/facilities/{id}/courts`, `GET /api/courts/{id}/slots?date=` | Find courts, court details and slot status (FR-012, FR-014) |
| Player | `POST /api/bookings` `{courtId, slotIds}` | Hold 1–4 consecutive slots as Pending, fee = rate × hours (FR-015 – FR-017, FR-021) |
| Player | `GET /api/bookings/mine`, `GET /api/bookings/{id}`, `POST /api/bookings/{id}/cancel` | Booking history and cancellation (FR-052 – FR-054) |
| Player | `POST /api/payments/checkout` `{bookingId}`, `POST /api/payments/{id}/verify`, `POST /api/payments/{id}/abandon`, `GET /api/payments/mine` | Xendit checkout, check on return, close an unpaid checkout, payment history (FR-022 – FR-027, optional) |
| Xendit | `POST /api/payments/webhook` | Invoice callback, verified with `XENDIT_CALLBACK_TOKEN` and re-checked with Xendit's API |
| Any signed-in user | `GET /api/notifications`, `GET /api/notifications/unread-count`, `POST /api/notifications/{id}/read`, `POST /api/notifications/read-all` | In-app notifications about bookings |

Unpaid Pending bookings expire after the court's payment time limit and their slots become Available again (FR-019). A background job checks every 15 seconds, and every booking request checks first.

## Roles
PLAYER, FACILITY_ADMIN, SYSTEM_ADMIN. Self-registration creates players only. The first system administrator is created on backend startup when the `ADMIN_EMAIL` and `ADMIN_PASSWORD` environment variables are set (only if that email does not exist yet). Passwords are hashed with BCrypt.

## Database design
See `docs/ERD.md` for the entity relationship diagram and `docs/sql/` for the tables added in each increment.

## CURRENT PHASE: Project Hardening (due Dec 10, 12:59 AM)
NO new features. Only fix issues, validation, security, data integrity,
external-integration resilience and tests for what already exists.
Work only on the current git branch's area.

## Branch workflow
Each task gets its own branch from `develop`:

```bash
git checkout develop
git pull
git checkout -b <branch-name>
# ... Claude Code does the work, you test ...
git add -A
git commit -m "<clear message>"
git push -u origin <branch-name>
```

