# Daura Live Quiz: Learn Salah

28 December 2026. Nothing is built yet.

## Summary

Daura Live Quiz is a live quiz on Learn Salah, held every Friday: everyone gets the same 25 questions at the same moment, and the top 3 enrolled players win. It takes about 10 minutes and opens from a button at the end of the Learn Salah screen.

- **You run it from an admin page on Cloudflare.** Day, time, number of questions and seconds per question change there, with no app update.
- **You choose who plays for the prize.** Players register with their email and a code, and admins enroll the prize players from that list. Everyone else plays the same quiz and gets a report card, but cannot take a winning place.
- **The server keeps the time and the score.** A phone never receives the right answer before the question closes, so results are fair.
- **It needs a new small service,** `daura-quiz`, beside the two Daura already has on Cloudflare (`daura-family` and `daura-search`).
- **Three things must be settled before building:** who checks the questions, whether children may take part, and what the prize is. All are under Decisions needed.

## How a round works

```mermaid
flowchart LR
  A["Register<br>any time until 1 minute before<br>name, email, code, reminders"] --> B["Join<br>the last minute<br>anyone can join and just play"]
  B --> C["Play<br>about 10 minutes<br>same 25 questions for everyone"]
  C --> D["Results<br>top 3 enrolled win<br>all get a report card"]
```

1. **Register.** Open until 1 minute before the start. The player gives a name and email, confirms the email with a code, and picks reminders. Only registered players can be considered for the prize.
2. **Join.** In the last minute the button changes to Join and opens a waiting room with a countdown. Anyone not registered gives only a name and just plays, without a chance at the prize.
3. **Play.** Every phone shows the same question at the same time. The player taps one of four answers, and the first tap is final.
4. **Results.** The server adds up the points and sends the winners and each player’s own report card.

Joining closes at the start. A player who joined and lost connection can come back, but questions missed meanwhile score 0.

### Two ways to play

The app asks “How do you want to play?” before anything else, and says plainly what each choice gives.

|  | Play for the prize | Just play |
| --- | --- | --- |
| What the player gives | Name and email, confirmed with a code | Name only |
| When | Until 1 minute before the start | In the last minute |
| Same questions and own report card | Yes | Yes |
| Can win 1st, 2nd or 3rd | Yes, if an admin enrolls them | No |

Registering takes three steps: name and email, the 6-digit code, then reminders. After that the app shows where the player stands:

1. **Email confirmed.** The organiser can now see them.
2. **Waiting for the prize list,** then **You’re in the prize round** once an admin enrolls them. They also get an email.
3. **Join on Friday at 8:59 PM.** Players who were not chosen are told they can still play everything.

- **Codes** work once, for 10 minutes, and stop after 5 wrong tries. A new code can be sent, and the email can be corrected.
- **The next Friday is one tap.** The phone remembers the confirmed email.
- **Someone who just plays** can still set reminders, and is invited to register when they see their results.
- **Email sending must be working before launch,** as nobody can register without the code. Check Cloudflare’s current price and daily limit for emails against the number of players expected.

### Reminder choices

The player can pick more than one:

- 1 hour before
- 10 minutes before (on by default)
- When joining opens, 1 minute before (on by default)
- Add to calendar

Each can be a notification with sound or a silent one. The phone schedules them itself, so they arrive even with the app closed. Tapping one opens the quiz.

## Rules and scoring

Knowledge decides the winner, and speed only separates equal scores.

- **Questions:** 25, picked at random for each round. Everyone gets the same ones in the same order, or scores could not be compared. The four answers are shuffled on each phone.
- **Time:** 20 seconds each, changeable to 15. Start with 20, because Urdu readers have four answers to read as well.
- **Points:** 10 for a right answer, 0 for a wrong or missed one. The highest possible is 250.
- **Equal points:** the player with the lower total time on their right answers is placed higher. If that is equal too, they share the place.
- **Strict limit:** the server closes each question. It allows half a second for a slow network, then accepts nothing more.
- **One entry per email, and one per phone,** in each round.

### Who can win

Only players enrolled by an admin can take 1st, 2nd or 3rd place, whatever points the others have.

| Player | Plays all questions | Can win a place | Sees at the end |
| --- | --- | --- | --- |
| Registered and enrolled | Yes | Yes | Winners, and own report card with place |
| Registered, not enrolled | Yes | No | Winners, and own report card |
| Just playing, not registered | Yes | No | Winners, and own report card |

The report card of a player who is not enrolled shows points, right answers and average time, but no place. The app says so before the quiz starts, so nobody is surprised at the end.

## Screens

The [Daura Live Quiz mock-ups](README.md) show these screens and the admin page.

### The button in Learn Salah

One card sits last on the Learn Salah screen, after the 11 chapters. It changes with the time:

| When | The card says | Tapping it |
| --- | --- | --- |
| Before, not registered | Daura Live Quiz · Friday 9:00 PM · **Register** | Opens “How do you want to play?” |
| Before, registered | You’re registered · waiting for the prize list | Shows what happens next; changes reminders, cancels or deletes the registration |
| Before, enrolled | You’re in the prize round · starts in 1 day | The same page, showing they were chosen |
| Last minute, registered | Starts in 0:42 · **Join** | Opens the waiting room |
| Last minute, not registered | Starts in 0:42 · just play, without the prize · **Join** | Asks for a name, then opens the waiting room |
| Running, joined | Quiz is on · **Return** | Goes back to the current question |
| Running, not joined | Quiz is on · next one Friday | Opens the next round’s registration |
| Finished | See results · next one Friday | Opens the last results |
| Quiz turned off | The card is hidden |  |

Times are shown in the player’s own time zone.

### Inside the quiz

- **Waiting room:** countdown, how many have joined, and the rules in three lines.
- **Question:** number (7 of 25), a timer bar, the question and four large answers. After a tap the answer is marked as sent.
- **Answer:** for 4 seconds, the right answer in green, the player’s own choice, and their points so far.
- **Results:** gold, silver and bronze trophies for the top 3 enrolled players, with name and points. Below is the player’s own report card: points, right answers out of 25, average time, and place if enrolled.
- **Review:** all 25 questions with the right answers, each with a link to its lesson.

Questions appear in the language chosen in Learn Salah: English, Urdu or Roman Urdu. The timer also needs a spoken form for VoiceOver and TalkBack, and colour must never be the only sign of a right answer.

## Questions

The quiz needs a bank of 150 questions, each in three languages. That is six times what one round uses, so no question has to repeat within three rounds.

Each round takes a fixed share from every chapter, so it always covers the whole of Learn Salah:

| Chapter | Lessons | In the bank | In each round |
| --- | --- | --- | --- |
| 1. Introduction (only the terms: pillar, condition, obligation, Sunnah) | 13 | 6 | 1 |
| 2. Facing the Qiblah | 1 | 6 | 1 |
| 3. Standing and the Sutrah | 8 | 18 | 3 |
| 4. Intention and Takbeer | 6 | 18 | 3 |
| 5. Recitation | 6 | 18 | 3 |
| 6. Ruku’ | 4 | 12 | 2 |
| 7. Sujood | 7 | 24 | 4 |
| 8. Tashahhud | 5 | 12 | 2 |
| 9. Third and fourth rak’ahs, Qunoot | 4 | 12 | 2 |
| 10. Final Tashahhud, Salawat, Salam | 8 | 18 | 3 |
| 11. Pictures (name the position) | 2 | 6 | 1 |
| **Total** | **64** | **150** | **25** |

### Examples

| Question | Right answer | Page |
| --- | --- | --- |
| Where does one look while standing in prayer? | At the place of sajdah | 25 |
| Who raises the voice with the takbeer? | Only the imam | 23 |
| What is said while rising from the ruku’? | Sami’allahu liman hamidah | 33 |
| Where is the qunoot in witr, according to this book? | Before the ruku’ | 42 |
| How many things does one seek refuge from in the final tashahhud? | Four | 44 |

Page means the page number in the app’s own book file. These examples and the ones in the mock-ups are public, so leave them out of the prize rounds.

### Schools of law differ

Learn Salah follows Shaykh al-Albani’s book, which says it does not keep to one school. Some of its rulings differ from Hanafi practice, such as where to place the hands and moving the finger in tashahhud. A player taught otherwise could be marked wrong for what they were taught.

- Leave disputed points out of the first rounds.
- Where one is asked, begin it with “According to this book”.
- Have a scholar approve every question and answer, in all three languages, before it is used.

## Admin page

You run everything from a private web page on Cloudflare, outside the app. Only people you invite can sign in, with a code sent to their email.

| Page | What you do there |
| --- | --- |
| Next round | See the time and how many have registered; change the settings; cancel the round |
| Players | See who registered, with name and email; find a player by email; enroll them for the prize or take them out; remove a bad name |
| Questions | See every question with its correct answer; search by word or chapter; add, correct, approve or switch off a question |
| Results | See every player’s points and answers, enrolled or not, and download the list |
| Users | Invite people to this admin page by full name and email, or remove them |
| History | See past rounds, winners, and who changed what on this page |

### Admin users and sign-in

There are no passwords. An admin signs in with a code sent to their email.

1. You enter the person’s full name and email on the Users page and tap Send invite.
2. They get an email with a link to the admin page. The invite works for 7 days and can be sent again.
3. They enter their email, receive a 6-digit code, and type it in to sign in.

- **Codes:** each works once, for 10 minutes, and stops after 5 wrong tries.
- **Unknown emails:** the page shows the same message for any address, so nobody can find out who the admins are.
- **Removing a user** signs them out at once. The last user cannot be removed.
- **The first user** is set up once when the service is installed.
- **All users have the same rights** in the first version, including seeing the correct answers. So an admin should not play for the prize.
- **Email sending must be turned on** for `mujassir.com` in Cloudflare, for admins and players alike.

### Enrolling players for the prize

1. A player registers in the app and confirms their email with a code.
2. They appear on the Players page with their name and email. The email tells you who they are, as two players can share a name.
3. You find them by email and tap Enroll.
4. The app shows the player “You’re in the prize round”, and an email tells them too.

People who just play give no email, so they are not in this list and cannot be enrolled.

Enrolling is for one round and closes at the start. A button enrolls last week’s players again, if they have registered for the new round.

## Settings on the admin page

You change these on the admin page, and the app picks them up the next time it is opened.

Suggested first values: the title Daura Live Quiz, 25 questions, 20 seconds each, 4 seconds for the answer, joining 60 seconds before, 10 points, and at most 2,000 players.

| Setting | What it does | Allowed |
| --- | --- | --- |
| Quiz title | The name shown on the card, in reminders and in the results | Up to 30 characters |
| Schedule | The day, time and time zone it is held each week | Any day and time |
| One special date | Replaces the weekly day once | A date, or empty |
| Max questions | Questions in each quiz | 5 to 50 |
| Max answer time for each question | When a question closes | 10 to 60 seconds |
| Quiz is on | Turns the quiz on or off for everyone | On, off |
| Seconds the answer shows | How long the right answer shows | 2 to 10 |
| Joining opens | How long before the start joining opens | 30 to 600 seconds |
| Points for a right answer | Points for each one | 1 to 100 |
| Max players | Most players in a round | 1 to 2,000 |

- **Changes lock 5 minutes before the start,** so every phone has the same time and rules. Cancelling still works after that.
- **A mistake cannot break a round.** The page refuses a value that is not allowed.
- **If there are fewer approved questions than the maximum,** the quiz uses the ones there are.
- **Avoid changing the title or time in the last day.** Reminders are set on each phone, and change only when the app is next opened. The page warns you about this.

## Server design

A new Cloudflare Worker, `daura-quiz`, runs the quiz. Like the other Daura services, its code goes in the [LearningManagementSystem](https://github.com/mouzam-dev/LearningManagementSystem) repository, and it gets its own address, such as `daura-quiz.mujassir.com`.

| Part | Job |
| --- | --- |
| Worker | Receives the app’s requests and checks them |
| Durable Object, one per round | Holds the players, opens and closes each question, keeps every answer, works out the places |
| Admin page | Settings, players, questions, results and users; the Worker sends the email codes and checks the sign-in on every request |
| D1 database | The settings, the question bank, registered players with their emails and who is enrolled, past results, admin users, and the log of admin changes |

A Durable Object is one small program that all players of a round connect to. That gives everyone one clock and one score list. `daura-search` already uses one to count questions.

### What the app calls

| Call | Purpose |
| --- | --- |
| `GET /v1/next` | The next round, its state and the server’s time |
| `POST /v1/code` | Send a 6-digit code to the player’s email |
| `POST /v1/register` | Register with the code, change the name, or cancel |
| `DELETE /v1/player` | Delete the player’s email, name and answers |
| `GET /v1/rounds/{id}/play` | The live connection (WebSocket) for joining, questions and answers |
| `GET /v1/rounds/{id}/results` | The winners and the player’s own report card |

The server limits how many codes one phone or one email can ask for, so nobody can use the quiz to flood a stranger’s inbox.

### Order of events

1. Five minutes before the start, the round locks the settings and draws its questions.
2. At the start it sends question 1, without the right answer, and the moment it closes.
3. It stores each answer with its arrival time, then closes the question and sends the right answer.
4. After the last question it works out the places among enrolled players only, sends the results and saves them.

Phones count down with the server’s time, so a wrong clock on a phone does not matter. The round is saved as it goes, so it continues after a server restart.

### What is kept

- **Player:** a random number made for the quiz, the name, the platform, and whether enrolled. For registered players, also the confirmed email.
- **Answer:** question, choice, right or wrong, and time taken.
- **Result:** place, points, right answers and total time.

### Size and cost

No extra charge is expected on the Workers Paid plan that `daura-family` already needs. A round with 500 players uses about 1,100 billed requests and 75 GB-seconds. The plan [includes](https://developers.cloudflare.com/durable-objects/platform/pricing/) 1 million requests and 400,000 GB-seconds a month.

One Durable Object handles [about 1,000 requests a second](https://developers.cloudflare.com/durable-objects/platform/limits/). The first limit of 2,000 players is our estimate from that, and has to be proven with a load test.

## Fairness, privacy and special cases

### Keeping it fair

- **Questions stay out of GitHub.** Both Daura repositories are public, so the bank lives only in the Cloudflare database and a private file.
- **They stay out of the app too,** where they could be read before the quiz.
- **One person can own several emails.** A confirmed email shows the address is theirs, not that they entered once. Enroll only people you know, once each.

### Names and children

The quiz is the first feature that shows one user’s name to others, which changes what Daura has promised.

- **Privacy policy:** it says that without an account nothing about you or your children is sent. It must describe the quiz, including the email address, before release, as must the privacy answers in both stores.
- **App Review notes:** they say Daura has no user-generated content. A name others can see needs a word filter, a way to report it, and the Remove button on the admin page.
- **Name rules:** first name or nickname, 20 characters at most, no links or numbers that look like a phone number.
- **Children:** the safest first version hides the quiz in children’s profiles and on children’s devices.
- **Deleting:** answers are deleted after 30 days. A registered player’s name and email are kept until they delete them in the app, or after 6 months without playing. Only totals for each question are kept, to find ones that are too hard or unclear.
- **Emails:** only admins see them. They are never shown to other players, and are used only for codes and quiz messages.

### Prize rules

A prize makes this a contest, and both stores have rules for those. Check Apple’s guideline 5.3 and Google Play’s contest rules before release.

- The app shows the official rules: who can be enrolled, how winners are chosen, what the prize is and how it is sent.
- The rules say that you run the contest, and that Apple and Google do not.
- Taking part stays free.
- Winners are contacted at their registered email. Anything else needed to send a prize is asked from them only, outside the app.

### When something goes wrong

| Case | What happens |
| --- | --- |
| Internet drops | The app reconnects and goes to the current question |
| App is closed or a call comes in | The quiz goes on, and missed questions score 0 |
| Notifications are refused | Registration still works, and the app shows how to turn them on |
| Fewer than 3 enrolled players | Only the places that exist are shown; with nobody enrolled, there are report cards but no winners |
| The round is full | The player is told, and can register for next Friday |
| The time is changed | The app shows the new time and moves the reminders when next opened |
| You turn the quiz off | The card disappears; reminders already set are removed when the app is next opened |

**iPhone reminders:** iOS keeps only 64 waiting notifications for an app, and the weekly salah alerts already use many. The quiz needs a few places reserved, or its reminders could be dropped.

## Build order

The questions can start now, as writing, translating and checking them does not wait for any code.

1. **Questions.** Write 150, translate them, and have a scholar approve them.
2. **Mock-ups.** The card, registration, waiting room, question, results and admin page, for your approval.
3. **Server.** Registration with email codes, live round, results and the admin page, tested with simulated players up to the limit.
4. **iPhone and iPad.** All screens and reminders.
5. **Android.** The same screens, against the same server.
6. **Private trial.** One full round with a few people on both platforms, on a weak connection too.
7. **Release.** Updated privacy policy and store answers first, then both apps, then the quiz turned on in the admin page.

### Ready to launch when

- Two phones with different clock settings show and close each question together.
- An answer sent late is refused, and the right answer never reaches a phone early.
- A player who loses connection returns to the right question.
- Changing the time on the admin page changes it in the app without an update.
- Places and equal scores match a result worked out by hand, and a player who is not enrolled never takes a place, even with the most points.

## Decisions needed

| # | Question | Recommendation |
| --- | --- | --- |
| 1 | Who approves the questions? | A scholar you name, before any round |
| 2 | May children take part? | Not in the first version |
| 3 | What time on Friday, and in which time zone? | An evening time, clear of Jumu’ah and the salah times where most players live |
| 4 | 15 or 20 seconds? | 20 at first, then adjust after the trial |
| 5 | Does speed earn points? | No, it only separates equal scores |
| 6 | Can someone join after the start? | No |
| 7 | Both platforms at once? | Yes for the launch, with iPhone built first |
| 8 | What is the prize, who sends it, and who is the first admin user? | Settle the prize before release, as the rules in the app must name it; the first admin invites the others |
