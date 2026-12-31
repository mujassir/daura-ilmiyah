# Daura Live Quiz: API between the server and the apps

Contract version 16. The server, the iOS app and the Android app are all built against this file.
A change is agreed with the coordinating session first, and then made here, before any code uses it.

- Times are integer milliseconds since 1970 UTC. The apps count down with `serverTime`, never the phone's clock.
- Errors are `{"error":{"code","message"}}`. Apps ignore fields and message types they do not know.
- Texts are `{"en","ur","roman"}` and hold only the languages allowed in that round.
- `languages` is the languages an admin allows, at least one, always in the order `en`, `ur`, `roman`. With one, the app
  shows it as plain text and offers no choice.
- Every id (round, option, lesson) is a JSON string.
- A round keeps its `id` when an admin changes its time or date, so reminders can be moved by it.
- `device` is a UUID the app makes for the quiz. `platform` is `ios` or `android`.
- `Bearer` means `Authorization: Bearer <player token>`.
- Production address: `https://daura-quiz.mujassir.com`. Local: `http://localhost:8791` for iOS, and `http://localhost:8792`
  for Android (from the emulator `http://10.0.2.2:8792`): two servers, so that their test rounds do not cancel each other.

Notes on version 8:
- `rules` holds every language an admin wrote, also ones the round does not allow, so that the prize rules never disappear.
- `closed` arrives about half a second after `closesAt`, once late answers are in. `until` is always `closesAt` + 2 s.
- `results` answers `not_ready` before the start too, not only while the round runs.

Notes on version 12:
- Every player has the round's questions in an order of their own (decision 53). No message or field changed, so an app built
  for version 11 needs no change. `index` in `question`, `next`, `closed`, `answer`, `accepted`, `late` and `review` is the
  position for that player: 0 is the first question they see, not the same question for everyone.

Notes on version 13:
- Someone can join while the round runs, until its last question opens (decision 68). New: `round.current`, `first` and `firstOpensAt`
  in `welcome`, `me.first` in the results. An app without them sees no change: it offers no late joining, as before.

Notes on version 14:
- `POST /v1/named` is new: an enrollment with a name only is told to the server (decision 69). No other message changed. An older
  server answers 404 `not_found`: the app keeps the enrollment on the phone and sends it again later.

Notes on version 15:
- An answer can be changed until the question closes (decision 72). No message or field changed. An app from before sends one answer
  only, and needs no change. An older server keeps the first answer, so the server is deployed before the apps that offer a change.

Notes on version 16:
- Certificates (decision 73). New: `certificate` in the results, `GET /v1/certificates`, `POST /v1/certificates/{id}/name`,
  `POST /v1/signin`, and `for` in `POST /v1/code`. An app without them sees no change.
- Previous quizzes (decision 74). New: `GET /v1/quizzes`. `review` is empty once a player's answers are deleted, 30 days after the
  quiz; before, it called every question missed.
- The certificate of attendance (decision 81) is only in the admin page. Nothing changes for the apps. Under `/admin/api/certificates/{roundId}`,
  with an admin's session: `POST /design` `{pdf}` adds the PDF in base64, up to 1 MB, or removes it with null; `POST /name` `{keys, name?, arabicName?}`
  sets one or both names of a person, and an empty `arabicName` removes it; `POST /attendance` `{keys}` -> `{pdf, people: [{name, arabicName}]}`, or 409 with
  `not_completed`, `no_design` or `off`. The list has `design`, and `arabicName` for each person.

## HTTP

### `GET /v1/next` (Bearer optional)
```
{ serverTime, on, title,
  rules: {en?,ur?,roman?} | null,
  round: { id, startsAt, joinOpensAt, registerClosesAt,
           state: "open"|"joining"|"running"|"finished"|"cancelled",
           questions, answerSeconds, points, joined, current: { index, opensAt } | null, languages } | null,
  following: { id, startsAt, languages } | null,
  lastResults: <round id> | null, lastResultsStartsAt | null,
  me: { name, email, registered, enrolled, followingRegistered, invited, approvesAt|null,
        rounds: [{ id, title, startsAt, joinOpensAt, enrolled, approvesAt|null }] } | null }
```
- `round` is the running round while one runs, otherwise the next one. `following` is the one after it.
- `me.invited`: this player's confirmed email is on the auto-approve list, and no admin took them out of `round`. Sent only with
  their own token. It registers nobody: the app shows "Confirm my place", which is the usual `POST /v1/register`.
- `me.approvesAt` (ms): registered for `round` and enrolled by itself at this time, a minute after registering. Null when nothing is
  waiting, also once `enrolled` is true. `me.rounds[].approvesAt` is the same for each quiz. It is a plan, not a promise: an admin
  can take someone out meanwhile, so only `enrolled` says that they are in. When joining opens, nobody waits any longer.
- Missing `invited` or `approvesAt` (an older server) means false and null.
- `me.registered` and `me.enrolled` are about `round`. Careful: people read "enrolled" for `registered`, and
  "approved" for `enrolled` (decision 45). The field names stay. `rules` are the prize rules, null until an admin writes them.
- `round.joined` is how many have joined; 0 before joining opens.
- `round.current` is the question that is on, and when it opened; in the pause still the one before; before the start the first one, with
  `startsAt`. The card counts on from it by `answerSeconds` + 2 seconds. A player can join late while `index + 1 < questions`. Null for a
  cancelled round. Missing (an older server) means that nobody can join after the start.
- `round` is null while no quiz is planned, also with `on: true`: an admin can plan several quizzes, on any
  dates, and `round` is the earliest that has not ended. `following` is
  only set while a cancelled round is still shown and a new one is planned.
- `me.rounds` is every quiz the player is registered for that has not ended and is not cancelled, earliest first, `round`
  included. The apps set, move and remove a registered player's reminders by this list. Reminders someone set without
  registering ("Enroll with name only") are kept by the phone, follow that quiz by its `id` in `round` or `following`, and go when it is
  cancelled or over.
  With `on: false` it is empty.
- `on: false` hides the card. A token that is no longer known gives `me: null`, not an error.

### `POST /v1/code` `{email, device}` -> 204
Errors: `invalid` 400, `too_many` 429, `email_failed` 502, `not_configured` 503.

### `POST /v1/register`
- First time: `{roundId, name, email, code, device, platform}` -> `{token, me}`
- Later, or to change the name, with Bearer: `{roundId, name, device, platform}` -> `{token, me}`
- Cancel, with Bearer: `{roundId, cancel: true}` -> `{me}`

`roundId` may be `round.id`, `following.id` or, to cancel or change the name, any `id` in `me.rounds`. Errors: `wrong_code` 401, `unauthorized` 401, `bad_name` 400,
`closed` 409, `full` 409, `already_registered` 409.

### `POST /v1/named` -> 204
- `{roundId, name, device, platform}`: enrolled with a name only, or with another name. One for each phone and round.
- `{roundId, device, cancel: true}`: taken back. Also when there was none, or the quiz is over.

Admins see the name. It holds no place, and joining does not need it. Errors: `bad_name` 400, `closed` 409, `full` 409, `too_many` 429. Only `bad_name`
stops the player; for the others the enrollment stays on the phone. Without a connection it is sent later.

### `DELETE /v1/player` (Bearer) -> 204

### `GET /v1/rounds/{id}/results` (Bearer player token, or the `key` from `welcome`)
```
{ roundId, title, startsAt, questions, prizePlayers, languages,
  winners: [{ place, name, points, prize }],
  me: { name, registered, enrolled, points, right, total, first, averageMs|null, place|null } | null,
  review: [{ index, text:{en,ur,roman}, options:[{id, text:{en,ur,roman}}],
             correct, yourChoice|null, chapter, lesson|null }] }
```
`winners` is the top three as everyone sees it. `prize: true` is a prize player with that place. When fewer than three of them
have a point, the spots that are left hold the best of the other players with `prize: false`: shown after the prize players and
marked "Just playing", with the spot as `place`, but their own `me.place` stays null. A missing `prize` (an older server) means
true. `prizePlayers` is how many enrolled players took part, for "5th place of 42". `averageMs` is over right answers. `place` is null unless enrolled with at least one point. `chapter` is 1 to 11; `lesson` is the lesson id in the
app's Learn Salah book file. `review` is in the order this player had the questions, and `index` is the position in it. `me.first` is the position of the first question they got: 0, or more for someone who joined late.
`me.total` and `review` then leave out the questions before it, and `questions` is still all of the round. Error: `not_ready` 409; try again after a second. Two winners can share a `place`.

`certificate`: the player's certificate for this quiz, or null (decision 73). It can come, change or go later:

```json
{"roundId":"…","title":"Daura Live Quiz","kind":"both","result":"1","state":"waiting","name":"Yusuf","nameFixed":false,
 "course":"Sifat Salat an-Nabi ﷺ Course","instructor":"Shaikh Inam Ullah","quizDate":"2027-01-29"}
```

- `kind`: `course`, `both` (the course and its quiz) or `quiz`. `result`: `1`, `2`, `3`, `top5` or `top10`; null for `course`.
- `state`: `waiting` until an admin approves a 1st, 2nd or 3rd place, else `ready`. One that was taken back is not sent.
- `instructor` is null for `quiz`, and `quizDate` for `course`. The apps draw the certificate themselves.

### `GET /v1/quizzes` (Bearer) -> `{quizzes: [...]}`
The quizzes this player took part in, the latest first, up to 100: `{roundId, title, startsAt, points, right, total, place}`, the last
six as in the results. The app keeps those played with a name only by itself.

### `GET /v1/certificates` (Bearer) -> `{certificates: [...]}`
All of this player, the latest quiz first, each as above.

### `POST /v1/certificates/{id}/name` `{name}` (Bearer player token, or the `key` from `welcome`) -> `{certificate}`
`id` is the round's. The player confirms the name on it, once, up to 40 characters, also while it waits. `bad_name` (400), `fixed`
(409, confirmed before or set by an admin), 404 without a certificate.

### `POST /v1/signin` `{email, code}` -> `{token, name, email}`
Confirms an email without enrolling, to see its certificates. The code comes from `POST /v1/code` with `"for":"certificates"` added,
which sends one also while no quiz is open. `wrong_code` (401), `no_certificate` (404).

### `POST /v1/report` `{roundId, name, device}` -> 204
Reports a name others can see.

## The live round: `GET /v1/rounds/{id}/play` (WebSocket, JSON text messages)

The app speaks first:
```
{ type:"join", device, platform, token?, name?, key? }
```
`token` for a registered player, `name` for someone who just plays, `key` (from `welcome`) to come back.

From the server:
```
{ type:"welcome", serverTime, startsAt, key, joined, total, languages, first, firstOpensAt|null, me:{name,registered,enrolled} }
{ type:"count", joined }
{ type:"question", serverTime, index, total, text:{..}, options:[{id,text:{..}}], opensAt, closesAt, yourChoice|null }
{ type:"accepted", index, choice }
{ type:"late", index }
{ type:"closed", serverTime, index, yourChoice|null, until }
{ type:"next", serverTime, index, total, text:{..}, options:[{id,text:{..}}], opensAt, closesAt }
{ type:"finished", roundId }
{ type:"cancelled" }
{ type:"error", code, message }      then closes
```
- Joining is possible until the last question opens. Whoever joins after the start gets the questions from the next one on, each with its
  whole time: `first` is the `index` of their first question, and `firstOpensAt` when it opens, null once it has. They are told nothing of
  the ones before. After that `closed` is the error, also for a round that is over.
- Nothing sent during the round says whether an answer was right, which one is right, or how many points anyone has.
  Those come only from `results`, after `finished`. `until` is when the next question opens, or when the round finishes.
- Every question stays open for the full `answerSeconds`, however early anyone answers. No answer by `closesAt` is a missed
  question.
- The next question always opens 2 seconds after `closesAt`, whenever anyone answered. With 10 seconds: at 12, every time.
  After the last question, `finished` comes after the same 2 seconds. The pause is fixed, not a setting.
- `next` is the coming question, sent ahead so that it is on the phone when it opens: right after `closed`, and for the first
  question 2 seconds before `startsAt`, or after `welcome` for someone who joins in the pause or in those 2 seconds. Never earlier. The app keeps it
  hidden, also from screen readers, and shows it at `opensAt` by server time.
- `question` still comes at `opensAt` and always wins: same `index` replaces what `next` gave, times included, without
  resetting the screen or an answer. An app without a `next` shows the question when `question` comes.
- An answer to the coming question that arrives at or after its `opensAt` is accepted, also if the server has not sent `question`
  yet. One that arrives before gets `late` and is not used up.
- If the server was held up, `question` can come with later times than `next` gave, even after the app's own timer ran out or the
  answer got `late`. The app then opens the question again with the new times, and any answer not yet `accepted` can be given again.
- Apps follow `closed.until` and the next `question`, and never work the time out themselves.
- A round has one set of questions for everyone, but each player gets them in an order of their own: at the same `index`, with
  the same `opensAt` and `closesAt`, two phones show different questions. A player keeps their order through reconnects and on
  another phone. The ids of a question's options are the same for everyone.
- `index` starts at 0. `question` never holds the right answer, and is sent again after a reconnect.
- After a reconnect in the pause after a question, the server sends that `question`, its `closed`, and then `next`.
- Error codes: `not_open`, `closed`, `full`, `bad_name`, `unknown_player`.

From the app: `{ type:"answer", index, choice:<option id> }`. It can be sent again with another `choice` until `closesAt`:
the last one counts, with the time it was made. The same choice again changes nothing, not even its time. Every answer is
answered with `accepted` or `late`. If neither comes within 1.5 seconds, or the connection was lost, the app sends the same
answer again until `closed`. `accepted` holds the choice the server has now: while the question is open, one with another choice than
the player's last is about an earlier tap, and the app goes on sending. A change that comes too late gets `accepted` with the choice kept
before, and `closed.yourChoice` is always the one that counts. Until `accepted`, the app says "Sending…", never "Answer sent". Answers sent
before `welcome` get no reply, so after a reconnect the app waits for `welcome`, then sends the answer again. The plain text `ping` is answered `pong`.
Each phone shuffles the options itself and keeps that order for the question.

## Names
1 to 20 characters, no links, nothing like a phone number. The server decides; apps show `bad_name`'s message.
