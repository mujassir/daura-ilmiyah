# Daura Live Quiz service

The server behind **Daura Live Quiz**, the live quiz on the Learn Salah book, in the Daura apps for iPhone and
Android, and the admin page that runs it. Everyone gets the same questions, one at a time and at the same moments, each player in an order of their own. Anyone may play; only
players that an admin approved for the prize round can take 1st, 2nd or 3rd place.

What the apps call is described in [API.md](API.md), and what was decided about the quiz in [DECISIONS.md](DECISIONS.md).
The apps are in [ios/](../ios/) and [android-native/](../android-native/).

| Part | Cloudflare product | What for |
|---|---|---|
| API and admin page | Workers, with static assets | Every request, and `/admin/` |
| Live round | Durable Objects | One object for each round: its players, clock and answers |
| Auto-approve timer | Durable Objects | One object, with its alarm at the next time somebody is to be approved |
| Database | D1 | Settings, rounds, players, questions, results, users of the admin page |
| Email | Email Sending | Codes, invites to the admin page, "you're enrolled", "you're in the prize round" |
| Timer | Cron Triggers | Every 5 minutes: plan the next round, approve anyone the auto-approve timer missed, delete what is old |

**The quiz is off** until someone turns it on in the admin page.

## What you need to provide

1. **Workers Paid plan** on the Cloudflare account, for Email Sending to players.
2. **A D1 database.** It exists; its id is in `wrangler.jsonc`. For another account, make one and put its id there.
   ```bash
   npx wrangler d1 create daura-quiz
   ```
3. **The address.** `daura-quiz.mujassir.com` in `wrangler.jsonc` (`routes` and `PUBLIC_URL`). The apps are built with it.
4. **Email.** Turn on Email Sending for the domain, then set `EMAIL_FROM` in `wrangler.jsonc`. While it is empty,
   nobody can enroll or sign in to the admin page.
5. **The first user of the admin page.** Used only while there are no users; invite the others on the Users page.
   ```bash
   npx wrangler secret put FIRST_ADMIN_EMAIL
   ```
   ```bash
   npx wrangler secret put FIRST_ADMIN_NAME
   ```
6. **The database tables, then the service.**
   ```bash
   npm run migrate
   ```
   ```bash
   npm run deploy
   ```
   **Deploy only from this folder**, `web-admin/`, and apply new migrations before the deploy. No other copy of the code
   is a source for the live service.
7. **Questions**, on the Questions page, in every language the quiz allows. Many at once: "Import from Excel" there. They are not in this
   repository, because it is public and they hold the right answers. A round draws only approved questions that are
   complete in all of its languages, and one with no such question is cancelled.
8. **Quizzes**: "New quiz" creates each one, with its own date and settings. "Run again" starts a new one from a quiz that has ended. Write the prize rules there too, then turn quizzes on.

Still to be decided by people, not by this code: who approves questions, the day, time and time zone, the prize, and who
the first user is.

## Commands

```bash
npm install
```
```bash
npm test
```
```bash
npm run dev
```
```bash
npm run dev:android
```

`npm run dev` serves `http://localhost:8791`, for the iOS app. `npm run dev:android` serves `http://localhost:8792`, for the
Android app (from the emulator `http://10.0.2.2:8792`). Each has its own database, so their test rounds do not cancel each
other; add `--port 8792` to the commands below for the second. No email is sent; what would have been sent is at `/dev/mail`. Sign in at
`http://localhost:8791/admin/` as `admin@example.com`. While one runs:

```bash
npm run dev:round -- --in 90 --questions 5
```
```bash
npm run dev:round -- --none
```
```bash
npm run dev:round -- --enroll someone@example.com
```
```bash
npm run dev:round -- --mail
```
```bash
npm run dev:round -- --answers
```

Or in Docker, at `http://localhost:3300/admin/`, with a database of its own that stays when it is stopped or built again. Run the same
command after changing the code. Only this computer can open it.

```bash
docker compose up -d --build
```

The first `dev:round` command above starts a round in 90 seconds with placeholder questions (also `--answer`, `--join`, `--max`, and
`--languages en,ur`). `--then 600` plans a second quiz too, starting that many seconds after the first.
`--keep` plans one more, for example an earlier one, and keeps those already planned with who enrolled for them. `--none` leaves the quiz on with nothing planned: with the last results if there are any, with none
when `--no-results` is added, or with fresh ones, from a short round it plays itself, when `--results` is added. The last lists the right answers of the newest test round, which phones are never told before the
end. Without `--keep`, a new test round replaces the ones before on that server. Changing a source file restarts the server and breaks off a live round. The `/dev`
routes exist only when `ENVIRONMENT` is `local` or `test`; never deploy with those.

## How it works

- **Two words.** *Enrolled* means signed up with a confirmed email; *approved* means in the prize round. The code, the database and
  the API keep older names: there `registered` is enrolled, and `enrolled` is approved. So `dev:round -- --enroll` approves someone.
- **Enrolling** closes when joining opens. One enrollment for each phone and each email. **A quiz locks** 5 minutes
  before the start, or when joining opens if that is earlier. Cancelling still works.
- **The auto-approve list** (under Players) holds emails, for every quiz. Whoever is on it and enrolls is approved for the prize round a minute
  later, or at once when joining opens sooner than that. Before that, the service checks that they are still
  enrolled, still on the list, and that no admin decided otherwise meanwhile. Adding someone who is enrolled already
  approves them straight away. Taking someone off the list leaves a place they already have. Someone an
  admin took out of the prize round, or removed from a quiz, is never approved automatically for that quiz again, also not
  after cancelling and enrolling again; only an admin's own Approve, by name, brings them back. “Approve the last quiz’s players” leaves them out and says so.
- **If that timer is late or lost,** nobody is left waiting: everyone still waiting is approved when joining opens, by the
  round's own clock, and what is due is also approved when a quiz locks, when that player's app asks for the next quiz or
  joins, and every 5 minutes.
- **For tests,** `--var APPROVE_WAIT_MS:5000` makes the minute shorter; it is read only on a local server.
- **Emails to players:** a code, "you're enrolled", and "you're in the prize round". Someone an admin has to approve gets
  "enrolled" at once, and "prize round" when approved. Someone on the auto-approve list gets only "prize round", when the
  approval is saved; if it does not happen although they are still enrolled (taken off the list, or taken out by an admin),
  they get "enrolled" at that moment instead. Whoever cancelled, or whose quiz was cancelled, gets nothing more. Each of the two
  goes out at most once a day for each quiz, its time and each person, however often someone cancels and enrolls again, and "prize round" once
  for each enrollment, whatever an admin presses. If the service stops in between, what is missing is sent within 5
  minutes, as long as the quiz has not started. Their texts are [below](#emails).
- **Quizzes** are created one by one, as many as you like, each with its own date, time, title, limits and languages;
  nothing repeats by itself. Two cannot run at the same time. The app shows the next one, and the one after it when that
  has ended. Changing the date or time of a planned quiz keeps its enrollments. On or off, and the prize rules, are
  shared by all of them.
- **During a round** phones are never told the right answer, whether an answer was right, or any points. All of that comes
  with the results, after the end.
- **The next question** is sent to phones during the 2-second pause, and the first one 2 seconds before the start. The app
  keeps it hidden until it opens, so that a slow connection costs nobody time. It never goes earlier: this is a prize quiz.
- **Joining late** is possible until the last question opens. A late joiner gets the questions from the next one on, and the result is out of
  those. A quiz runs to its end also when nobody has joined.
- **Every question** stays open for the full answer time, however early anyone answers, and the next one opens 2 seconds
  after it closes. The first answer is final. Answers up to half a second late are taken, for slow networks; with none in
  time, the question is missed.
- **Allowed languages** are a setting: at least one of English, Urdu and Roman Urdu. Phones get only those texts.
- **Places** go by points, then by the total time on right answers. An exact tie shares the place (1, 1, 3). Players
  who are not approved for the prize round, or have 0 points, are listed with no place.
- **Questions** are drawn in proportion to the chapters. One can be approved when it is complete in at least
  one language. Changing or adding any words sends it back for approval.
- **The admin page** has no passwords: a code by email, then a cookie for 7 days. Removing a user signs them out at once.
  They can see the right answers, so they should not play for the prize.
- **Roles:** a system admin can do everything. An admin can too, except add, change or remove a system admin. An editor
  can do everything except manage users. The first user is a system admin. Nobody can remove themselves or change their
  own role, so there is always one left.

## Emails

The words are in `src/email.ts`; change them there and here together. `{…}` is filled in. All but the invite to the admin page
have one look, made by `layout()` there: a heading, boxes or steps, and a small note under a line. They have no button, link or
picture. The plain-text copy says the same in the same order, and that copy is what a local server keeps.

**Code**, to confirm an email. Subject: `{code} is your {title} code`

> **Confirm your email**
>
> Your verification code<br>**{123456}** (large, in a green frame)
>
> 1. Go back to Daura-e-Ilmiyah.
> 2. Enter the code within 10 minutes.
> 3. You’re enrolled. An admin then approves players for the prize round.
>
> Never share this code. If you did not ask for it, you can ignore this email.

**Admin code**, to sign in to the admin page. Subject: `{code} is your {title} admin code`

> **Sign in to the admin page**
>
> Your verification code<br>**{123456}** (large, in a green frame)
>
> Enter this code on the admin page to sign in. It works for 10 minutes.
>
> Never share this code. If you did not ask for it, you can ignore this email.

Some mail apps offer to copy a code when they recognize one; nothing can turn that on. To help them, the code is one piece of
plain text without spaces, right after "Your verification code", and there is no other long number in the email.

**Enrolled**, for a new enrollment that an admin has to approve, or when an automatic approval did not happen. Subject: `You’re enrolled for {title}`

> {title}
>
> **You’re enrolled**
>
> Assalamu alaikum {name},
>
> You are enrolled for {title}.
>
> **{Friday 1 January 2027}**<br>{3:00 PM, Riyadh time (GMT+3)}
>
> **Waiting for approval** (amber)<br>You are not in the prize round yet: an admin approves players before the quiz, and we email you when you are approved.
>
> If you win, we contact you at this address. Open Daura-e-Ilmiyah and tap Join when joining opens, just before the start.
>
> The app shows the day and time where you are. You get this email because you enrolled with this address. You can cancel or delete your enrollment in the app.

**Approved**, by an admin or from the auto-approve list; for the list it is the only email. Subject: `You’re in the prize round of {title}`

> {title}
>
> **You’re in the prize round**
>
> Assalamu alaikum {name},
>
> You are approved for the prize round of {title}.
>
> **{Friday 1 January 2027}**<br>{3:00 PM, Riyadh time (GMT+3)}
>
> **Approved for the prize round** (green)<br>You can win 1st, 2nd or 3rd place.
>
> If you win, we contact you at this address. Open Daura-e-Ilmiyah and tap Join when joining opens, just before the start.
>
> The app shows the day and time where you are. You get this email because you enrolled with this address. You can delete your enrollment in the app.

## What is kept

| What | How long |
|---|---|
| Answers to each question | 30 days |
| A player's email and name | Until they delete it in the app, or 6 months after they last used it |
| Emails on the auto-approve list | Until a user takes them off, or that player is deleted. They may be of people who never enrolled, so the privacy policy must mention the list. Never in logs, downloads or the text of History |
| Who an admin took out of a quiz | 30 days after the quiz, like enrollments, or until the player is deleted |
| Points and places | Kept; under "Deleted player" once the player is gone |
| Who enrolled with a name only | 30 days after the quiz, or until they delete it in the app. The name, the phone's quiz id, iPhone or Android, and when |
| Players who did not enroll | A name in the results, no email |
