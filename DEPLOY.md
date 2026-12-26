# Putting Maatram online

**Live now**
- Website: https://maatram-ecru.vercel.app  (officials: https://maatram-ecru.vercel.app/admin)
- API: https://maatram-api-b83z.onrender.com  (Render, PostgreSQL `maatram-db`)
- Code: https://github.com/Raxulff/maatram (private). Every push to `main` redeploys both.
- Officials and the office sign in with their usual passwords; the hosted copy only holds
  bcrypt hashes (`deploy/seed/officials.csv`), never the plain passwords.

**Still to do (needs your own accounts)**
1. Render -> maatram-api -> Environment -> add `MAIL_PASSWORD` (from `.env`) to turn on OTP emails.
2. (Done 2026-11-29) Google Cloud Console -> Credentials -> OAuth client -> Authorised JavaScript origins ->
   add `https://maatram-ecru.vercel.app` so student Google sign-in works on the live site.
3. Before real use, set `SEED_DEMO=false` on Render (it only matters for a fresh database).
4. Not needed: `/ask` works with our own small AI. For longer free answers with Claude: create a key at https://platform.claude.com/keys/api-keys (a Claude Console account with some credit),
   then Render -> maatram-api -> Environment -> add `ANTHROPIC_API_KEY`. Without it our own AI answers.
   Set a monthly spend limit in the Console too. The key belongs only there: never in the code, in chat or in the website.

Commits must be authored by the GitHub account owner (Vercel Hobby blocks other authors);
this repository's git config is already set to that.

---

The website goes on **Vercel**; the Java API and its PostgreSQL database go on **Render**
(Vercel cannot run a Spring Boot server). Vercel forwards every `/api/...` call to Render,
so people only ever see the Vercel address.

## 1. GitHub (private repository)
Create an empty **private** repository on github.com, then in this folder:

    git remote add origin https://github.com/<you>/maatram.git
    git push -u origin main

`.env`, `seed/`, `exports/` and `data/` are never pushed.

## 2. Render: API + database
1. render.com -> **New -> Blueprint** -> pick the repository. It reads `render.yaml`
   and creates `maatram-api` and the `maatram-db` PostgreSQL database.
2. Fill in the values it asks for (copy them from your `.env`):
   OFFICE_EMAIL, OFFICE_PASSWORD, GOOGLE_CLIENT_ID, MAIL_HOST, MAIL_PORT,
   MAIL_USERNAME, MAIL_PASSWORD, MAIL_FROM. JWT_SECRET is generated for you.
3. `maatram-api` -> **Environment -> Secret Files** -> add a file named
   `officials.csv` with the contents of `seed/officials.csv` (the officials' logins).
4. Deploy. When `https://maatram-api-b83z.onrender.com/api/auth/config` opens, the API is up.
   If Render gave the service a different address, put that address in `vercel.json`.

## 3. Vercel: the website
vercel.com -> **Add New -> Project** -> import the same repository -> **Deploy**
(the settings come from `vercel.json`). You get `https://<name>.vercel.app`.

## 4. Google sign-in
console.cloud.google.com -> APIs & Services -> Credentials -> your OAuth client ->
**Authorised JavaScript origins** -> add `https://<name>.vercel.app`.

## Good to know
- Render's free API sleeps after 15 idle minutes; the first visit then takes ~1 minute.
  Open the site a few minutes before a demo (or use a paid instance).
- Render's free database is deleted after 30 days; upgrade it to keep data longer.
- The demo data (820 students, 10 events) is created on the first start because
  `SEED_DEMO=true`. Set it to `false` on Render before real use.
