# Daura Live Quiz: decisions

What the user decided after the plan and mock-ups were made. This file and `API.md` win over the plan, the mock-ups, any
brief and any earlier message. The coordinating session keeps it up to date. Read both files again after a context summary,
and before saying that work is done.

## During the quiz
1. Every question shows a timer: a bar and the seconds left, from `opensAt` and `closesAt`.
2. The question stays for the full answer time set by the admin, whenever the player answers. The screen stays the same after
   an answer: the choice is marked "Your answer" in a neutral colour, with "Answer sent", and the timer runs on to 0. Until then
   the answer can be changed (point 72).
3. No answer in time is a missed question, 0 points.
4. The next question always comes 2 seconds after the timer reaches 0 (10 seconds: at 12), for everyone together. This is not
   a setting. The line in the pause is "Next question", with no number. "Time is up" shows if nothing was chosen. After the
   last question it is "Working out the results…".
5. No right answers, no right or wrong, and no points during the quiz: not on screen, by sound or vibration, on the card, or in
   anything the server sends. There is no answer screen (`Answer.png` is dropped) and no `reveal`.

## At the end
6. Results show the winners, points and the player's report card, with right, wrong and missed.
7. "See all answers" lists every question with the right answer, the player's choice (or Missed) and a link to the lesson.

## Quiz language
8. Admin setting "Allowed languages": English, Urdu, Roman Urdu. At least one; all three ticked at first. Locks before the start
   like the other settings.
9. Two or three allowed: registering and the name-only join both show "Quiz language" with only those, one already selected.
   One allowed: it shows as plain text, such as "Quiz language: English", with nothing to select or change.
10. Selected at first, from the allowed ones: the player's earlier quiz choice, then Learn Salah's language, then Urdu if the
    phone is in Urdu, then English, then the first allowed. If an earlier choice is no longer allowed, the app says so once.
11. It can be changed until the first question. It is kept on the phone and does not change Learn Salah's language.
12. Questions, answers, digits and page direction follow it. Other wording is English.
13. A question can be approved when complete in at least one language. A round draws only approved questions complete in every
    allowed language. Any change to an approved question's text takes its approval away.

## The card, results and reminders
14. "See who won" shows for results under 7 days old that this phone has not opened, until joining opens for the next round or
    the player registers for it, with a small "Register for the next one" link. Results already there the first time a phone
    reaches the server count as seen. Afterwards "See the last results" is a small link on the card.
15. A cancelled round says "This quiz is cancelled", with the next date and Register.
16. Running, not joined, but registered for the next round: Details, not Register.
17. The weekday always comes from `startsAt`; "Friday" is never fixed text.
18. The card in the last minute takes a registered player straight to the waiting room. A reminder or `daura://quiz` opens the
    quiz page with a Join button.
    The waiting room has the line "The right answers and your points come at the end".
19. Reminders belong to one round id: moved with it, removed with it, and set again for a new round only if registered for it.
20. A parent's reminders still arrive while a child's profile is open, but opening one asks for the parent's check. A child's
    own device never shows the quiz.
21. The question screen has a small Leave button. The quiz goes on and the card shows Return.
22. The shuffled order of the answers stays the same after the app is killed and reopened.

## Admin page
23. It follows the look of the user's `or-tracker-dashboard` app, not the green and cream of the mock-ups.
24. There is no setting for the answer screen or for the pause.
25. Results shows missed questions apart from wrong ones, on the page and in the download.

## Any date, not weekly
This changes the plan, and points 14 to 19 where they speak of a next round.

27. A quiz can be on any date. An admin sets one date and time for each quiz; there is no weekday and no special date. The apps
    and the admin page never say "every week", "next week" or a fixed "Friday".
28. Quiz on, no quiz planned (`round` null): the card stays, with the title and "The next date will be announced here", and no
    Register. "See who won" shows first, by the rules in 14, without its Register link; afterwards "See the last results" is the
    small link.
29. Running, not joined, with no next date: "Quiz is on", "Joining has closed", and no button. A cancelled round with no new date
    says "This quiz is cancelled" and "The next date will be announced here".
30. Someone registered before keeps their confirmed email, so registering for a newly planned quiz is one tap. Reminders for a
    past, cancelled or removed quiz are taken away; none are set until the player registers again.

## Admin roles
31. Three roles: `system_admin`, `admin` and `editor`. An admin manages users, but cannot remove or change a system admin. An editor
    manages everything except users.

## Live service
32. Live at https://daura-quiz.mujassir.com, with the quiz turned off. The apps are tested only on the local servers, never on the
    live one.

## Details settled by the coordinator
33. An answer with no reply within 1.5 seconds is sent again, the same one, until the question closes. "Sending…" shows until the
    server confirms it, then "Answer sent". On `late`: "Too late", and the question counts as missed.
34. Cancelling a registration during the round changes nothing; it works again after the end.
35. Winners' names are shown only to people who registered or played: "See who won" and "See the last results" need `me` or that
    round's key. On any other phone the card goes straight to the next date, or to "The next date will be announced here".
36. Several quizzes can be planned at once, each with its own title, date, limits and languages; they cannot overlap. The apps know
    only `round`. When a quiz ends, the next planned one becomes `round` straight away, so point 14 decides the card: the results
    first. Someone in the live quiz stays in it, up to and including its results, whatever `round` is by then.
37. Someone can be registered for several quizzes. Reminders are kept for each quiz in `me.rounds` (the two soonest), moved when
    its time changes, and removed when it is no longer there, cancelled, or the quiz is turned off. An earlier quiz planned later
    changes nothing for the later one. This replaces "one round id" in 19 and "past, cancelled or removed" in 30.
38. When the card is about a quiz the player is not registered for, and `me.rounds` has a later one, a small line says
    "You are also registered for Friday 20 January", with that quiz's date.
39. Nobody takes a place with 0 points: no place and no congratulations. With prize players but no winner, the results say
    "Nobody won this time: no prize player had a right answer." With no prize players: "There were no prize players in this quiz."
40. The next question is sent to the phone during the 2-second pause, hidden, and appears exactly when it opens, so a slow
    connection costs nobody time. The first one is sent 2 seconds before the start. Never earlier: it is a prize quiz.
41. Admins keep a list of emails that are approved automatically, for every quiz. Someone on it is never registered by themselves:
    the card says "You're invited to the prize round", with "Confirm my place" (one tap, no code) and "Not this time" (hides it for
    that quiz on this phone). They are approved 1 minute after confirming, or at once when joining is about to open.
42. Someone an admin took out of a quiz's prize round stays out of it, also if they enroll again, until an admin approves them.
43. Enrolling sends an email and a notification from the app (for people on the auto-approve list, point 46 wins). The one planned for `approvesAt` says "Daura Live Quiz: see if your
    prize place is confirmed." A push when an admin approves by hand comes later; that person gets the email.
    Details are in auto-approve-app-instructions.md in the shared notes folder.
44. Before anyone enrolls, the app says clearly how to get into the prize round: confirm the email, then an admin approves.
    The same words in both apps. "Approved", not "chosen"; "prize round", not "draw" (winners are decided by score, not by luck).
    - "Play for the prize", three points: "Confirm your email with a code. If you win, we contact you there." / "An admin then approves
      you for the prize round" / "Once approved, you can win 1st, 2nd or 3rd place". Below them, small: "Enrolling alone does not put
      you in the prize round."
      Email known: the first point is "Your email {email} is confirmed. If you win, we contact you there."
      Invited: the second is "You're invited: you are approved about a minute after you confirm".
    - Under the email field: "We send a code to check that it is yours, and contact you there if you win. Other players never see it."
    - Enrolled page: "Email confirmed" / "If you win, we contact you at this address."; "Waiting for approval" / "You are not in the
      prize round yet. An admin approves players before {day} {time}. We email you when you are approved."; then "Approved for the prize
      round" / "You can win 1st, 2nd or 3rd place."; join line: "Not approved? You still play every question and get your report card."
    - Card: "Waiting for approval", not "Waiting for the prize list".
    - Waiting room, enrolled but not approved: "You are not in the prize round this time. You play every question."
    - Results, enrolled but not approved: "You were enrolled but not approved for the prize round this time, so this score has no place."
    - Email "enrolled": "You are not in the prize round yet: an admin approves players before the quiz, and we email you when you are
      approved. If you win, we contact you at this address." Email "approved": "You are approved for the prize round of {title}. If you
      win, we contact you at this address."
45. What people read says "enroll", never "register", everywhere in the quiz: apps, emails, admin page and error messages. This
    replaces the words in every point above. The button on the quiz card and the title of the form: "Enroll for Quiz". On the
    choose page: "Enroll with email". Registering closes at -> Enrolling closes at; You're registered -> You're enrolled;
    Registered as -> Enrolled as; Not registering? -> Not enrolling?; registration -> enrollment. Spelled with two l's.
    Enrolled means: signed up with a confirmed email. Approved means: in the prize round. Never use "enrolled" for approved.
    Names in the code, the database and the API stay, and there `enrolled` means APPROVED and `registered` means enrolled.
    Only the quiz: signing in to Family and everything else in the app keeps its words.
46. One message for people on the auto-approve list: a single email and a single notification, about being approved, after the minute.
    Everyone else gets "enrolled" at once, and "approved" when an admin approves them (the email; the push comes later).
    If a planned approval does not happen although the person is still enrolled, they get the "enrolled" email then, so nobody is left
    without one. The "approved" email names the day and time. The app's pages still show the about-a-minute text during the minute.
47. The emails have a layout, each with a plain-text copy, and no button or link.
    - "Enrolled" and "approved": heading, greeting, a gray box with day and time, a colored status box (amber "Waiting for approval" /
      green "Approved for the prize round", "You can win 1st, 2nd or 3rd place."), the line about contacting winners, how to join,
      small print.
    - The code email: heading "Confirm your email", the code large in a green-bordered box under "Your verification code", in one piece
      of plain digits, and three steps (go back to the app; enter the code within 10 minutes; "You're enrolled. An admin then approves
      players for the prize round."). The admin sign-in code looks the same, without the steps.
    - The subjects stay as they are after point 45.
48. On the question screen in Urdu, the counter is "سوال 1/4": the word in the Urdu font, on the right of the number; the number in ordinary
    digits, always read left to right (never "4/1"). (At first it was "1/4" without the word; changed by the user on 29 December.)
    English and Roman Urdu keep "Question 1 of 4". The screen reader still says "Question 1 of 4".
49. No sign of the chapter while the quiz runs: not on the question screen, not in what the server sends then, not in the question's own text.
    The chapter comes only afterwards, in "See all answers", where each question links to its lesson in Learn Salah.
    The made-up test questions therefore carry a plain running number, not "chapter.number".
50. "Share PDF" with the results, on iPhone, iPad and Android. Made on the phone; nothing new is sent to the server.
    On top the player's name, as given when enrolling (for someone who just plays, the name the app has for them; without one, no name line).
    Then the quiz and its date, place (if any), points, right, wrong, missed, average time; then every question with its answers, the right one
    and the player's own marked in words as well as color, and the chapter's name (a link to the lesson only if the app already has such links).
    In the player's quiz language, Urdu right to left with its own font. No email address, no other player's name.
51. On the question screen in Urdu, the seconds left are in ordinary digits ("19", not Urdu digits) and stand in the centre of the top line,
    over the bar, level with "سوال 4/10". With very large text on a narrow phone they may stay at the end of the bar. The answers keep their
    Urdu marks. English and Roman Urdu stay as they are. The screen reader text stays.
52. The quiz card stands on the Learn tab, as the last thing on the page, after "Prayer and Sunnah", and no longer on the Learn Salah page.
    A wide window with the sidebar (iPad, Android tablet) has no Learn page: only there the card stays at the end of Learn Salah. So there is
    always exactly one card, in one place, also when the window changes size. Everything the card says and does stays as it is, and so do
    reminders and `daura://quiz`. Children do not see it.

53. A quiz draws one set of questions, the same for every player, as many as the admin set. Each player gets them in a random order
    of their own: on the first question one player sees one of them and the next player another, so nobody can copy from the phone
    beside them. The clock is still one for everyone: every question opens and closes at the same moment on every phone. A player
    keeps their order if they come back or move to another phone. "See all answers" and the PDF list the questions in the player's
    own order. The admin's Results page and download keep one order for everyone (Q1, Q2, …), so answers to one question line up.
    The server does all of it; the apps did not change. (Asked by the user on 29 December.)
54. "Remind me to join" on the "Just play" card is now "Enroll with name only". It opens a page that takes the name and the quiz
    language (as in points 9 to 11), and then the reminders page as before. The name and the language stay on the phone: nothing
    is sent until the player joins, so the server, the admin page and the places in a quiz do not change, and the name is only
    checked when joining. Afterwards the "Just play" card says "Enrolled as {name}" with a way to change the name or language and
    the reminders, the quiz card on Learn says "Enrolled as {name}, to just play. Join on …" with "Details", and the join page has
    the name filled in, so joining is one tap. "Just play, without email" on the email form opens the same page (Android), or goes
    back to the cards (iOS). This is the one place where "enroll" does not mean a confirmed email (point 45): the card keeps
    "You cannot win a place" right above the button. (Asked by the user on 29 December.)

55. A quiz still to come is "Today" or "Tomorrow" on those two days, and its date on any other day: "Today, 9:00 PM your time",
    "Tomorrow, 9:00 PM", and from the third day on "Friday 8 January, 9:00 PM" as before. By the calendar day on the player's own
    phone, not by 24 hours: at 11 PM, a quiz at 1 AM is tomorrow. Everywhere in the quiz that names a coming day, in both apps: the
    card in Learn, "How do you want to play?", the name page, the enrolled page, the reminders page, and the lines "Join today at
    8:59 PM" (no "on"), "Enrolling closes at 8:00 PM today", "Next one: tomorrow", "You are also enrolled for tomorrow", "Enroll for
    tomorrow", "Cancel for today" and "An admin approves players before 9:00 PM today". Inside a sentence the word is in small
    letters. What is read later keeps the date: results, the PDF, notifications, the calendar entry and emails. Always in English,
    like the other wording (point 12). (Asked by the user on 29 December.)

56. The top three after a quiz is filled up when fewer than three prize players have a point. The prize players with a place always
    come first, whatever anyone else scored. The spots that are left show the best of everyone else, who just played or enrolled
    and was not approved: by points, then by the lower time, and never with 0 points. They are marked "Just playing". They are shown
    only: no prize, no place of their own on the report card, and nothing changes on the admin's Results page or in its download.
    The apps still say that someone who just plays cannot win a place. With no prize player among the three, the heading is "Top
    players", with the line from point 39 above them. Players equal in points and time share a spot, so there can be more than
    three. The name pages of someone who just plays now say "Other players see it if you are in the top three", and such a name
    can be reported like a winner's. This adds to points 35 and 39. (Asked by the user on 29 December.)
57. A quiz that has ended (finished, cancelled or not held) has "Run again" in the admin's list of quizzes. It opens the form for a
    new quiz with that quiz's settings, to edit, and an empty date. Saving makes a new quiz with an id of its own: questions are drawn
    again, players enroll again, and the earlier quiz keeps its results and winners. (Asked by the user on 29 December.)
58. The admin's Players page has a filter "Enrolled for quiz": the quizzes still to come, and past ones for as long as their list of
    people is kept (30 days). The list of a past quiz can be read but not changed. (Asked by the user on 29 December.)

59. Someone enrolled with a name only finds that first when they open the quiz again: a card "Enrolled as {name}" with the day, when
    to join, the reminders, and "Change". It takes the place of "How do you want to play?" and of the "Just play" card; "Play for the
    prize" stays below it. The card also has "Delete reminders", while there are any to come, and "Delete enrollment". Both ask first.
    Deleting the enrollment takes its reminders with it, as cancelling does; deleting the reminders leaves the enrollment. It all
    happens on the phone: the service was never told of the name (point 54), so there is no call for it. The name is forgotten too,
    unless it belongs to a confirmed email or to an enrollment for the other quiz. An entry in the phone's own calendar stays, and the
    question says so. In the last minute the join page is as before, with nothing to delete. Whoever has joined has given the name and
    answers to the service, and there is no delete button during the round. While one quiz runs, or after it is cancelled, the card
    can be about the next one: the line on the quiz of now stands above it, and deleting changes nothing in that quiz.
    This changes where point 54 shows "Enrolled as {name}". (Asked by the user on 29 December.)

60. The admin's list of quizzes and the Results page have "Questions": those drawn for that quiz, with all four answers, the right one
    marked, and the chapter. They are shown as they were asked, also if the bank changed since, and only when the quiz has ended (or was
    cancelled after they were drawn), so that nobody can pass them on before it. (Asked by the user on 30 December.)

61. The admin's Questions page has "Export to Excel" (the whole bank) and "Import from Excel". A row with an ID changes that question and a
    row without one adds a question; the same words again add nothing, and a row that is missing deletes nothing. The import first shows
    what is new, changed or wrong, and rows with a problem are left out. Nothing is approved by a file: new questions need approval, and
    an approved one with other words needs it again (as in the editor). Up to 500 new or changed questions at a time. (Asked by the user
    on 30 December.)
62. The questions of a quiz are drawn from the pool, as before, or chosen by an admin on the quiz's page, from a list with search and
    filters (chapter, never asked, chosen). Only approved questions that are complete in all of the quiz's languages can be chosen, 5
    to 50. All of them are asked, in place of Max questions. One that is no longer approved when the quiz locks is left out, and
    nothing takes its place; the quiz's page says so before. A new quiz, and "Run again", start with the pool. So for such a quiz the
    admins know the questions beforehand, unlike in point 60. (Asked by the user on 30 December.)
63. Players and Results are not in the admin's menu: they are opened from each quiz in the list. The auto-approve list and a line about
    reported names are on the Quizzes page. (Asked by the user on 30 December.)
64. A quiz can be set to start 1 minute from now (before: a little more than 5). It then locks as it is saved: its questions are drawn at
    once and it can only be cancelled. Enrolling closes when joining opens, so with a start that close people can only join and just
    play. While quizzes are off, a start within 5 minutes is refused, as the quiz would not be held. (Asked by the user on 30 December.)
65. A quiz's page has tabs: Details, Questions, Players, and Results once it has finished. Details and Questions are one form. Questions
    lists the chosen questions, and after the quiz the drawn ones (point 60). The buttons of each quiz in the list are icons with a
    tooltip, and with their names on a phone. (Asked by the user on 30 December.)
66. In the admin's list of quizzes, Enrolled and Played are written as 10 (2 + 8): the total, then in green those in the prize pool
    (approved) and in amber the others. If one of the two is 0, only the total stands there, in the color of the other. Someone enrolled with a name only was not in Enrolled, but is since
    point 70. After 30 days only the total of Played is left. (Asked by the user on 30 December.)
67. A quiz's page has a Live tab from when joining opens, and an open page turns to it by itself. It shows four screens, one after the
    other: joining, a question that is open, the pause after it, and the end. The result of the last question also stays under the next
    one, as the pause is too short to read it. Points and places change when a question closes. It never shows the words of a question
    before the end (point 60), and as every player has an order of their own, "Question 4" is the fourth one of each player. The end
    lists the three questions that the fewest had right. The screen can be opened again for a day. Phones are told none of it (point 5):
    an admin should not tell players how they stand. The page asks once a second. (Drawn, and approved by the user on 30 December.)
68. People can join late, while the quiz runs. This changes points 16, 29 and the ones that say nobody can join after the start.
    (Asked by the user, who chose card "B" of the mock-ups, on 30 December.)
    - The card while the quiz runs: "Quiz is on", "Question 6 of 15", a bar with one part for each question, "9 questions left" and "Join
      late". Whoever has joined sees the same card with "Return". "Left" does not count the question that is on.
    - A late joiner plays only the questions that are left, from the next one on, so that each has its whole time. Until it opens they see
      "Your first question opens in", and which questions they play.
    - Nobody can join once the last question is on. Then the card is as in points 16 and 29.
    - Their result is out of the questions they got ("7 of 9"), with "You joined at question 7". The ones before are not missed, and are not in
      "See all answers", the PDF or the admin's numbers, where they are "Not asked".
    - Someone approved for the prize round who joins late can still win. The others just play, and give a name first.
    - A full quiz takes nobody late. A quiz that nobody joined in time runs all the same, so that people can still join.
    - Places kept for enrolled players are free from the start on.
    - In the Live tab of the admin (point 67) every share is of those who got the question, and the question that is on says how many joined
      during it.

69. Admins see who enrolled with a name only, before the quiz: the Players page lists them under the enrolled players, without a button, as
    there is nothing to approve. This changes point 54: the name is sent when someone enrolls with it, and removed when they delete the
    enrollment, or 30 days after the quiz. The page in the apps says so. Those who enrolled with an older app show only once they join: their
    name was promised to stay on the phone, so an update does not send it. (Asked by the user on
    30 December.)
70. Enrolled in the admin page counts those who enrolled with a name only too, everywhere: the next quiz, the lists of quizzes, a quiz's page
    and its Players tab. This changes point 66. On the next quiz and in the lists, "7 by email, 3 with name only" stands under the number when
    there are any; the lists show them in amber, out of the prize pool. Someone who enrolled both ways on one phone counts once, as by email.
    They hold no place in the quiz, and who can win is as before. (Asked by the user on 31 December.)
71. A quiz's title may have 35 characters, before 30. The bar at the top of the apps' quiz pages cuts a long one short with "…"; the quiz
    card and the results wrap it. (Asked by the user on 31 December.)
72. A player can change their answer as often as they like until the timer reaches 0. Then the last choice is locked, and the next
    question comes after the same 2 seconds. This replaces "the first tap is final". (Asked by the user on 31 December.) The time that
    separates equal scores is that of the last change, so that a quick guess corrected later wins nothing over someone who thought first.
    Tapping the same answer again does not change its time.
73. Certificates, for the course and for its quiz. (Settled with the user on drawings, 31 December; "assumed" marks what was not asked.)
    - There are three: course completion, course and quiz, and quiz only. An admin marks who completed the course, in the quiz's
      Certificates tab, and can add someone who did not play, by name and email. Whoever passed the quiz gets the quiz's part.
    - Who passes: 60% right, which an admin can change for each quiz (assumed). Someone who joined late is measured by the questions they
      got (assumed). No certificate shows marks.
    - Result: 1st, 2nd and 3rd place, with a gold, silver or bronze seal, only for those approved for the prize round. Everyone else who
      passed: "Top 5" for the best five of all players together, "Top 10" for all others, also the 11th and after, as the user wants it.
    - 1st, 2nd and 3rd wait for an admin's approval. The others can be saved at once, in the apps, also by who played with a name only.
    - The instructor, Shaikh Inam Ullah, is on the two for the course. The quiz's date is in the sentence of "course and quiz" and on a
      line of its own on "quiz only". The course's own dates are on none. One logo, of the association.
    - The player checks the name once before saving it; after that only an admin changes it. An admin can take a certificate back
      (both assumed).
    - Nothing is issued or stored as a file: a certificate is worked out from the results and from what admins decided
      (`src/certificates.ts`). The apps and the web page draw it over the same pictures (`public/certificate`,
      `ios/Daura/Resources/certificate`), so change those together. ﷺ is a picture too, as fonts draw it at very different sizes.
    - An admin can email people a link to a page with their certificate, to print or save as PDF. The link holds a secret id, so whoever
      has it can open the page. Nothing is emailed by itself.
    - Quizzes that were over before this came have certificates turned off until an admin turns them on.
    - Deleting an enrollment deletes its certificates on the server. Those of people who just played go after 30 days, like their answers;
      the app keeps its own copy on the phone.
74. The apps list the quizzes someone took part in, with the results and the certificate of each. (Asked by the user on 31 December.) The
    server knows those played with a confirmed email, so they are there on a new phone too, but without the answers after 30 days. Each
    phone keeps its own copy of the results it has shown, with the answers. Those played with a name only are just on that phone.
75. The quiz card in the apps is one button, with a strip at its foot that says what a tap does: green, and gold only when it is time to
    join or return. Its links moved to the pages it opens: "See the last results", "My quizzes and certificates", enrolling for the next
    quiz, and the answers to an invitation. This replaces the links and buttons of the card in 14, 35 and 41. (Asked by the user on 31
    December, who chose it from drawings.)
76. With quizzes turned off in the admin page, the apps show nothing of the quiz on Learn: no card, and no button to earlier quizzes and
    certificates either. These come back when quizzes are turned on. (Asked by the user on 31 December.)
77. The results page no longer has a button to enroll for the next quiz, nor the links "My quizzes and certificates" and "Prize rules".
    The quiz page has them. (Asked by the user on 31 December.)
78. The results page has two share buttons, each on the card of what it shares: a gold "Share certificate", and under it "Share report card". Until the
    name is confirmed the first one says "Check name and share" and opens the certificate; before an admin approved it there is none. The
    same page is opened from "My quizzes". (Chosen by the user from drawings on 31 December.)
79. On the quiz's page one card stands for "See the last results" and "My quizzes and certificates": the latest quiz with the score and
    whether its certificate is ready, and under it "All my quizzes and certificates". Someone who did not play the last quiz sees "See who
    won" there. (Chosen by the user from drawings on 31 December.)
80. Whoever came first, second or third first sees a green page with a party popper: "Masha'Allah! You came 1st" and "See the results". The first
    place gets the most confetti. It is there once, when the results are opened for the first time, never for an older quiz, and it does not wait for the
    certificate's approval. With reduced motion the confetti is still. (Chosen by the user from drawings on 31 December.)
81. The association's certificate of attendance, beside the three of decision 73, which stay as they were. (Asked by the user on 31 December.)
    - Only for people marked as having completed the course, with the mark that was there already. The service refuses everyone else, and refuses
      all when one of several has no mark. Only an admin can download it, for one person or for all in one PDF; the apps do not know of it.
    - The design is the association's own PDF and stays as it is, also its marks: "80 out of 100, Very Good" is printed in its picture and is the
      same for everyone. Only the name is put in, in the place of the dots. (The user chose this over each player's own marks.) So this is the one
      certificate that shows marks.
    - The PDF has two signatures and a stamp, and this repository is public: an admin adds it to a quiz in the Certificates tab, and it is only in
      the database (`attendance_designs`). Never commit it, or a picture of it. The tests use a made-up one.
    - The page writes the names after the end of the PDF, so the design is kept byte for byte (`public/admin/attendance.js`). The browser draws
      the letters in Amiri, the font of the design, bold and in the gold of the course's title (asked by the user) (`public/admin/fonts`, under the SIL Open Font License), and joins Arabic and Urdu ones rightly. Their places are made for this one design, so another PDF is refused.
    - Both lines have the same name, unless an admin writes one in Arabic for the Arabic line. In the Arabic line
      it starts right after the words before it (asked by the user); in the English one a short name stands in the middle. A longer one runs on past the dots, and
      gets smaller letters only when there is no room left. (Assumed.)
    - The dots beside a person, here and in the list of players, open one form: the email, which cannot be changed, the English name and the Arabic name, with Save and Close. (Asked by
      the user.) So the page no longer offers to take a certificate back (decision 73); the service still can, and one that was taken back can be given
      back from the form. The English name is the one on the certificates: in the quiz a player keeps the name they chose, and the list of
      players shows both when they differ. The buttons of that list are icons.
    - A certificate that was taken back (decision 73) does not take this one away; unmarking the course does. (Assumed.)

## Local test servers
26. iOS uses port 8791 and Android 8792, each with its own state. Port 8787 belongs to an unrelated Docker container. Port 3300 is the service in
    Docker (`compose.yaml`), with a database of its own too.
68. The admin page was gone through as a whole. Quizzes starts with the next quiz on a card, then those after it, the soonest first, then
    the past and cancelled ones, the latest first. A quiz's page has its title and state at the top. Pages opened from Quizzes have a link
    back over their title in place of the button "All quizzes". On a wide window there is no bar over the page; the theme button is beside
    the name in the menu. The save bar says whether something is not saved, and a link in the page asks before it leaves such a form. Long
    explanations open from a line at the end of the page. (Asked by the user on 30 December, in general; the details were not.)
