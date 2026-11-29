# Maatram Volunteer Management Platform

P1 implementation: passwordless authentication, one-time student onboarding, profile/contribution verification queues, and audit entries.

## Stack
- React + Vite
- Spring Boot 3.3 + Spring Security
- MySQL 8.4
- Maven

## Run locally
1. Start MySQL:
   ```powershell
   docker compose up -d
   ```
2. Start the API:
   ```powershell
   mvn spring-boot:run
   ```
3. Start the React app:
   ```powershell
   npm.cmd install
   npm.cmd run dev
   ```

Open `http://localhost:5173`.

## P1 configuration
- Set `BOOTSTRAP_MODERATOR_EMAILS` as a comma-separated list before the API starts.
- Set `GOOGLE_CLIENT_ID` on the API and `VITE_GOOGLE_CLIENT_ID` on the React app for Google sign-in.
- Set `JWT_SECRET` to a long random secret outside local development.
- Set `OTP_DEV_ECHO=false` in production and integrate a mail/SMS provider for OTP delivery.

Example PowerShell:
```powershell
$env:BOOTSTRAP_MODERATOR_EMAILS="office@maatram.org"
$env:GOOGLE_CLIENT_ID="..."
$env:JWT_SECRET="replace-with-a-secret-at-least-32-characters"
$env:VITE_GOOGLE_CLIENT_ID="..."
mvn spring-boot:run
```

## P1 API
- `POST /api/auth/otp/request`
- `POST /api/auth/otp/verify`
- `POST /api/auth/google`
- `POST /api/auth/password` — development-only `a/a` credential login
- `GET /api/me`
- `POST/GET /api/student/profile`
- `POST/GET /api/student/contributions`
- `GET /api/moderator/profiles/pending`
- `POST /api/moderator/profiles/{id}/verify`
- `POST /api/moderator/profiles/{id}/reject`
- `GET /api/office/contributions/pending`
- `POST /api/office/contributions/{id}/verify`
- `POST /api/office/contributions/{id}/reject`

## P1 student dashboard APIs
- `GET /api/student/dashboard` — profile, submitted/verified totals and unlock state
- `POST /api/student/profile` — one-time onboarding
- `GET /api/student/profile` — authenticated student's profile
- `POST /api/student/contributions` — submit previous or current contribution
- `GET /api/student/contributions` — list the authenticated student's contributions
- `GET /api/student/contributions/{id}` — get one owned contribution
- `PUT /api/student/contributions/{id}` — edit a pending owned contribution
- `DELETE /api/student/contributions/{id}` — delete a pending owned contribution

## Official contribution APIs
- `GET /api/office/contributions` — list/filter contributions
- `GET /api/office/contributions/pending`
- `GET /api/office/contributions/approved`
- `GET /api/office/contributions/rejected`
- `GET /api/office/contributions/{id}` — complete contribution details
- `POST /api/office/contributions/{id}/verify` — approve with optional comment
- `POST /api/office/contributions/{id}/reject` — reject with reason/comment

## P2/P3 API (events, allocation)
- Moderator: `POST/PUT /api/office/events`, `POST /api/office/events/{id}/publish|close-applications|run-allocation|manual-add`,
  `POST /api/office/applications/{id}/remove`, `GET /api/office/events/{id}/applications|audit`
- Student: `GET /api/student/events`, `POST /api/student/events/{id}/respond`, `GET /api/student/notifications`
- Allocation weights: `maatram.allocation.contribution-weight` and `maatram.allocation.no-show-weight` (default 1.0 each).
  The ranking lives in `org.maatram.allocation.Allocator` (pure, unit-tested in `AllocatorTest`).
- Manual add/remove need a reason, are written to `audit_log`, and survive re-running allocation.

## Login pages
- `/login` Student planner: email + password, "Choose Gmail" (Google), Forgot pass, New student? Register, link to `/admin`.
- `/admin` Administration: email + password, Forgot pass, link to student registration.
- API: `POST /api/auth/login {email,password,portal}`, `POST /api/auth/register {email,code,password}`,
  `POST /api/auth/password/reset {email,code,password}` (codes come from `POST /api/auth/otp/request`), `POST /api/auth/google`.
- Officials: put their emails in `BOOTSTRAP_MODERATOR_EMAILS`, then use "Forgot pass" once on `/admin` to set a password.
- Passwords are BCrypt-hashed; 5 failed logins lock an email for 15 minutes; a code dies after 5 wrong guesses.
- The old `a/a` dev login was removed. Set `OTP_DEV_ECHO=false` in production and wire a mail sender.

## Google sign-in and email setup
1. Copy `.env.example` to `.env` and fill it in; start the API with `.\run-api.ps1`.
2. **Google:** console.cloud.google.com -> APIs & Services -> Credentials -> Create OAuth client ID -> *Web application*.
   Add `http://localhost:5173` under *Authorized JavaScript origins*. Put the client ID in `GOOGLE_CLIENT_ID`.
   The login page fetches it from `/api/auth/config`, so the frontend needs no extra variable.
3. **Email:** set `MAIL_HOST`, `MAIL_USERNAME`, `MAIL_PASSWORD` (Gmail needs an App Password). Once `MAIL_HOST` is set,
   codes are emailed and no longer shown on the page. Requests are limited to one code per 30 seconds per address.
