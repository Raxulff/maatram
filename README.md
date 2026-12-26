# Maatram Volunteer Planner

Maatram Foundation's scholars volunteer at physical verifications, tele-verifications, palm seed drives and school visits. Before this planner, every volunteering meant WhatsApp groups, spreadsheets and phone calls to find out who could come, and students still dropped out at the last minute.

The planner does that coordination for them. **Each person has one short job; the website does the rest.**

| Who | Their job | What the website does for them |
|---|---|---|
| **Student** | Tap free days once (or "every Saturday"), choose how far they can go, tap *I can come* | Shows what fits their days and their distance; says yes for them if they want; a fair seat; one scan to check in; a reminder the day before |
| **Anchor** (one per college) | Verify new students, one at a time, with a checklist | Weekly reminders to students who haven't shared free days; Excel of the college's students any time |
| **Zone in-charge** | Plan a volunteering from a template on the best day; show one QR at the venue | Everybody gets a turn; free seats offered to students who are free that day; attendance opens and closes by itself; Excel report when it ends |
| **Office (moderator)** | Oversee | Reports, exports, officials, all volunteering |

**Live:** https://maatram-ecru.vercel.app (officials: `/admin`) · API on Render · details in [DEPLOY.md](DEPLOY.md).

## How a volunteering flows

1. **Plan:** the zone in-charge picks a template (e.g. *Palm seed plantation*). The planner shows how many verified students can come on each of the next 30 days (free, near enough, and without another seat then). They pick the best day, add the place and publish.
2. **Say yes:** the students it suits are told, first of all those who are free that day. What is too far is labelled, not hidden. Students who switched on *Say yes for me* are added when the day is free and the place is in range, and they can still say no. If too few say yes, the app asks other students who are free that day, once.
3. **Everybody gets a turn:** however many students there are, the seats go in this order. (1) Whoever had a seat last time stands behind the others: the next one is for them. (2) **Most credits first.** Credits are waiting time: every yes without a seat brings 10, a seat uses them all, and they are never below 0. (3) With the same credits the zones, the colleges and the years take turns. (4) Then more volunteering points, then A to Z. With **1,000 students and 50 seats** everybody has been there once after 20 volunteering, and nobody twice (`Allocator`, `TurnShow`, `CreditService`). For work that needs experience the zone in-charge can choose *More points first* instead. Everyone sees who said yes and their own place in the order (names and colleges only).
4. **No silent drop-outs, no empty seats:** a seat is confirmed with *I'm coming* before a deadline (normally 48 hours). A seat nobody confirms goes to the next student by itself. When nobody is waiting, a free seat is offered to students who are free that day, and the first yes has it. Nobody ever holds two seats at the same time. The day before, students get a reminder.
5. **At the venue:** attendance opens by itself an hour before the start. The in-charge shows **one QR**; students scan it with the phone's own camera and are present. **One scan is enough.** No camera: type the 4 digits under the QR. No internet: show *My QR* to the in-charge, it is made on the phone itself. The in-charge can also tap *Present*, and marks made without internet are sent later by themselves.
6. **After:** it finishes by itself 3 hours after the end. Everybody who came gets a **certificate (PDF)**; its QR opens a page that says whether it is real. Students write what they did (up to two days after). The zone in-charge and the office get a notification and an Excel report (summary, attendance, college by college).

## Credits: how they go and how they come back

Every student has a **Credits** page: one number, what it means right now, and every line of the account.

| What happened | Credits |
|---|---|
| Said yes, got no seat | +10 |
| Got a seat | back to 0, and at the next volunteering the others go first |
| Got a seat and did not come | back to 0, and at the next two the others go first |
| There was a seat for everybody | nothing changes |
| Gave the seat back in time | nothing changes |

Nobody needs credits to say yes; they only decide who goes first. Points bring no credits, or the same students would come back again and again. Anchors, zone in-charges and the office see the same account in each student's profile, and can sort their students by who has waited longest.

## Why did I get this seat?

When the seats are given, the reason is written down for every student with the numbers of that moment, and shown in one sentence: *"You had 20 credits, more than those who are waiting"*, *"You and others had the same credits. Then the colleges take turns, and it was the turn of your college"*, or *"You had a seat not long ago, so this time the others went first"*. It names the step of the rule that really decided (`SeatReason`), also for those who did not get a seat.

## Physical verification: private and fast

A home visit is for one student for each home, and it does not wait:

- Students can say yes for two hours. Then **whoever lives nearest is asked first** and has **one hour** to answer (never at night). No answer: the next nearest is asked by itself. The in-charge sees who was asked, can call them, or ask the next one at once.
- **The address is shown to one student only**, after *I'm coming*, and it is gone from the phone when the visit is over. Whoever did not answer has never seen it. It is not in lists, messages, files or on the pages of other officials.
- Home visits use no credits and bring none.

## Show it to somebody: the practice run

**Volunteering → Show how it works** tells the whole way as a story, one screen and one button at a time, with one single account. It always says whose turn it is: the **office** plans a volunteering, the **zone in-charge** sends it to the students, the **anchor** checks somebody new, the **students** say yes, the seats fill, one can't come and the next moves up, they scan the QR at the venue, get their certificate, and everybody sees what happened to the credits and who goes the next time. At the end, 1,000 students and 50 seats as moving dots. **Everybody in the room can join with a phone** by scanning a QR; no account is needed. It runs through the same code as a real volunteering (`PracticeService`). No real student hears about it, it touches nobody's credits or reports, its certificates are stamped SAMPLE, and it is deleted with one tap or by itself after 8 hours.

## Ask the AI: for judges and guests

`/ask` is open to everybody. A judge taps a question or writes an own one, in English or Tamil, and **Claude** (Anthropic) answers in a few short sentences. The same helper opens next to the practice run (*Ask the AI*), where it explains the names on the screen: *"Why does Gokul have to wait?"*

- **It explains, it decides nothing.** Who gets a seat is a fixed rule (`Allocator`), and every reason is written down by the planner itself.
- **It knows only what we wrote down:** [ask/facts.txt](src/main/resources/ask/facts.txt) and [ask/answers.json](src/main/resources/ask/answers.json). If the answer is not there, it says so. It never gets data of real students; next to a practice run it gets the list on the screen (samples and guests).
- **It never leaves a judge alone.** No key, no credit or no internet to the AI: the page shows our own prepared answers from the same `answers.json`, and says that they are not from the AI.
- **The credit can't run away:** 12 questions a minute for one address, 200 a day for everybody together (`AI_QUESTIONS_A_DAY`), short answers, and the facts are read from the cache.

The website never sees the key; only the server calls Claude, with the official Java library (`AskService`). To turn it on, set `ANTHROPIC_API_KEY` on the server (see [DEPLOY.md](DEPLOY.md)). The model is `claude-opus-5-6`; `AI_MODEL` takes another one, for example `claude-haiku-5-5`, which costs a small part of it. On your own computer:

```powershell
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

## Impact page

`/impact` is open to everybody: hours, students, colleges, seeds and trees, homes, calls. Only what was checked counts, and real people and the sample students of the app are never mixed.

## Tamil and English

Students switch with one tap. The pages are written in English; in Tamil every text goes through one word list, [src/words/ta.js](src/words/ta.js), one line for each text (`English => தமிழ்`). To correct a word, change the right side of its line. The officials' pages are in English.

## Reaching students without WhatsApp groups

- **Pop-ups:** announcements and seat messages pop up the moment a student opens the app.
- **Phone alerts (free Web Push):** a student taps *Turn on phone alerts* once; every notification (verified, got a seat, confirm your seat, the day-before reminder, announcements) then reaches their phone's lock screen, even when the site is closed. On iPhone the site must first be added to the Home Screen (iOS 16.4+). Text messages to a phone number would need a paid SMS provider and DLT registration, so they are not used.
- **Calls:** each student's profile shows their anchor's and zone in-charge's name with a tap-to-call phone number.

## Excel files

Anchors and zone in-charges download, any time: their students; all volunteering of their college or zone with who went; one student's full record (from the student's profile); and, after each volunteering, the seat list and the report.

## Points

Physical verification 10 · tele-verification 3 · school visit 10 · palm seed plantation 10 · other volunteering 15. Points come from volunteering that was claimed and checked; a Maatram volunteering attended through this planner gives no points. Between students who waited equally long, more points go first.

## Joining and verification

- Sign-up is four steps: name and phone → college (scroll and search, grouped by zone) → degree and branch (scroll lists) → the year they joined. The end year is worked out from the course length (lateral entry supported).
- New students enter their **previous contributions once** in a step-by-step wizard (physical verification per year, tele-verification, palm seed, school visits, other). They cannot delete them later.
- The **anchor** reviews one student at a time: profile, contributions and photo links, a checklist, then *Verify*. Rejecting takes one tap on a reason; the student sees it, corrects the profile and sends it again. The next student opens automatically.
- **Outside volunteering** claims by verified students go to the zone in-charge.

## Security

- Email code or Google sign-in for students, password + bcrypt for officials, JWT sessions (30 days on a student's own phone, 8 hours everywhere else; a password reset ends them all); disabled officials are signed out immediately.
- Every office endpoint is scoped: anchors see their college, zone in-charges their zone.
- Only officials open, mark or finish attendance. The QR changes every few seconds and is signed, so an old picture of it does not work; a student helper (SPOC) can show it to the others, but never mark themselves.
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

Copy `.env.example` to `.env` and set `JWT_SECRET` (and mail settings for OTP emails). `SEED_DEMO=true` creates made-up students and volunteering for a presentation.

## Code map

- `src/main/java/org/maatram/`
  - `controller/`: REST endpoints (`/api/student/**`, `/api/office/**`, `/api/auth/**`)
  - `service/`: `AllocationService` (fair seats, waiting list), `SeatFiller` (no empty seats), `SeatClash` (nobody in two places), `AttendanceService` and `AttendanceCodes` (QR), `AvailabilityService` (free days, distance), `AskService` (the AI for judges), `AutoJoinService`, `EventAutomation` (what happens by itself), `EventService`, `StudentService`, `VolunteerPoints`
  - `config/`: seeds, schema clean-up for old databases, safe error handling
- `src/`: the React website
  - `main.jsx` (sign-in and start), `shell.jsx` (the frame with the menu), `shared.jsx` and `parts.jsx` (used everywhere)
  - `ask.jsx` (ask the AI), `open.jsx` (pages without signing in)
  - students: `student.jsx`, `volunteering.jsx`, `planner.jsx` (free days), `checkin.jsx` (attendance)
  - officials, loaded only for them: `office.jsx`, `office-events.jsx`, `attendance.jsx`
  - `public/sw.js`: phone alerts, and the files kept on the phone so the site opens without internet
- `deploy/`, `Dockerfile`, `render.yaml`, `vercel.json`: hosting
