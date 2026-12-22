# Maatram Volunteer Planner

Maatram Foundation's scholars volunteer at physical verifications, tele-verifications, palm seed drives and school visits. Before this planner, every event meant WhatsApp groups, spreadsheets and phone calls to find out who could come, and students still dropped out at the last minute.

The planner does that coordination for them. **Each person has one short job; the website does the rest.**

| Who | Their job | What the website does for them |
|---|---|---|
| **Student** | Tick free days once (or "every Saturday"), set how far they can travel, tap *I'm coming* | Shows only events they can reach; joins them automatically if they want; fair seat; QR check-in; reminders the day before |
| **Anchor** (one per college) | Verify new students, one at a time, with a checklist | Weekly reminders to students who haven't shared free days; Excel of the college's students any time |
| **Zone in-charge** | Create an event from a template on the best day; scan QR codes at the venue | Seats filled fairly; unconfirmed seats passed to the waitlist; attendance opens and closes by itself; Excel report when it ends |
| **Office (moderator)** | Oversee | Reports, exports, officials, every event |

**Live:** https://maatram-ecru.vercel.app (officials: `/admin`) · API on Render · details in [DEPLOY.md](DEPLOY.md).

## How an event flows

1. **Plan:** the zone in-charge picks a template (e.g. *Palm seed plantation*). The planner shows how many verified students are free and within reach on each of the next 30 days; they pick the best day and publish.
2. **Join:** students in the zone see it. Too-far events are labelled, not hidden. Students who switched on *Join automatically* are added when the day is free and the venue is in range.
3. **Fair seats:** every student who says yes earns a part of a seat (10 seats for 40 students = 0.25 credit). **Volunteering points make credits grow faster**, up to double at 50 points, so volunteering pays off while everyone still gets a turn. A seat uses 1 credit; a no-show uses 1 more. Most credits go first, then more points, then a random draw. For work that needs experience the zone in-charge can choose *More points first* instead. Everyone sees a "Who's going" board (name and college only; points are private).
4. **No silent drop-outs:** a seat must be confirmed with *I'm coming* before a deadline (normally 48 hours, never later than a day before). Unconfirmed seats go to the next student on the waitlist automatically, with notifications to both. *Can't come* frees the seat instantly. The day before, confirmed students get a reminder and can add the event to their calendar.
5. **At the venue:** attendance opens by itself an hour before the start. The zone in-charge scans each student's rotating QR code (30-second signed tokens, single use) at **entry and again at exit**. Only both count.
6. **After:** the event completes by itself 3 hours after the end. Attended students get a verified contribution and points; absences are recorded. The zone in-charge and office get a notification and an Excel report (summary, attendance, college-wise).

## Reaching students without WhatsApp groups

- **Pop-ups:** announcements and seat messages pop up the moment a student opens the app.
- **Phone alerts (free Web Push):** a student taps *Turn on phone alerts* once; every notification (verified, got a seat, confirm your seat, the day-before reminder, announcements) then reaches their phone's lock screen, even when the site is closed. On iPhone the site must first be added to the Home Screen (iOS 16.4+). Text messages to a phone number would need a paid SMS provider and DLT registration, so they are not used.
- **Calls:** each student's profile shows their anchor's and zone in-charge's name with a tap-to-call phone number.

## Excel files

Anchors and zone in-charges download, any time: their students; all volunteering of their college or zone with who went; one student's full record (from the student's profile); and, after each volunteering, the seat list and the report.

## Points

Physical verification 10 · tele-verification 10 · school visit 10 · palm seeds in one area 10 · other or outside volunteering 15 · a Maatram event attended (entry + exit) 10.

## Joining and verification

- Sign-up is four steps: name and phone → college (scroll and search, grouped by zone) → degree and branch (scroll lists) → the year they joined. The end year is worked out from the course length (lateral entry supported).
- New students enter their **previous contributions once** in a step-by-step wizard (physical verification per year, tele-verification, palm seed, school visits, other). They cannot delete them later.
- The **anchor** reviews one student at a time: profile, contributions and photo links, a checklist, then *Verify*. Rejecting takes one tap on a reason (the student sees it and can fix and resend). The next student opens automatically.
- **Outside volunteering** claims by verified students go to the zone in-charge.

## Security

- Passwordless OTP / Google sign-in for students, password + bcrypt for officials, JWT sessions; disabled officials are signed out immediately.
- Every office endpoint is scoped: anchors see their college, zone in-charges their zone.
- Only officials open, mark or complete attendance; student helpers can scan others but never themselves, and lose that power when they are no longer selected.
- Database errors never reach the browser; spreadsheet exports neutralise formula injection.

## Run it with one command (Docker)

```powershell
docker compose up --build
```

Then open **http://localhost:8080**. No secret keys or accounts are needed; demo data loads on the first start (about 2 minutes to build).

| Who | Where | Sign in |
|---|---|---|
| Student | http://localhost:8080/login | Register with any email; the code is shown on screen |
| Office | http://localhost:8080/admin | office@demo.maatram.org / maatram-demo |
| Anchor | http://localhost:8080/admin | anchor@demo.maatram.org / maatram-demo |
| Zone in-charge | http://localhost:8080/admin | zone1@demo.maatram.org / maatram-demo |

## Run it for development

Requirements: Java 17, Maven, Node 20+.

```powershell
./run-api.ps1          # API on http://localhost:8080 (H2 database in ./data, loads .env)
npm install
npm run dev            # website on http://localhost:5173
mvn test               # backend tests
```

Copy `.env.example` to `.env` and set `JWT_SECRET` (and mail settings for OTP emails). `SEED_DEMO=true` creates demo students and events for a presentation.

## Code map

- `src/main/java/org/maatram/`
  - `controller/`: REST endpoints (`/api/student/**`, `/api/office/**`, `/api/auth/**`)
  - `service/`: `AllocationService` (fair seats, waitlist), `AttendanceService` (QR, entry/exit), `AvailabilityService` (free days, travel range), `AutoJoinService`, `EventService`, `StudentService`, `VolunteerPoints`
  - `config/`: seeds, schema clean-up for old databases, safe error handling
- `src/main.jsx` + `src/styles.css`: the React website (student planner and the office)
- `deploy/`, `Dockerfile`, `render.yaml`, `vercel.json`: hosting
