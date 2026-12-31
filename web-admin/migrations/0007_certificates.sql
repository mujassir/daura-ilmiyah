-- What a quiz's certificates say. A quiz without a line here gives them, with the usual words (certificates.ts).
CREATE TABLE certificate_rules (round_id TEXT PRIMARY KEY, given INTEGER NOT NULL, course TEXT NOT NULL, instructor TEXT NOT NULL, pass_mark INTEGER NOT NULL);
-- Quizzes held before there were certificates give none, until an admin turns them on.
INSERT INTO certificate_rules (round_id, given, course, instructor, pass_mark) SELECT id, 0, 'Sifat Salat an-Nabi ﷺ Course', 'Shaikh Inam Ullah', 60 FROM rounds WHERE state = 'finished';

-- What an admin or the person decided about one person's certificate. Which one it is, is worked out from this and the results each time.
-- id is also the secret address of the certificate's page. The person is a player, someone who just played (entry_id), or an email an admin added.
-- fixed: the name can no longer be changed by the person. mailed: what the last email was about, like "both:1".
CREATE TABLE certificates (
  id TEXT PRIMARY KEY, round_id TEXT NOT NULL, player_id TEXT, entry_id TEXT, email TEXT, name TEXT, fixed INTEGER NOT NULL DEFAULT 0,
  completed INTEGER NOT NULL DEFAULT 0, approved_at INTEGER, withdrawn INTEGER NOT NULL DEFAULT 0, mailed TEXT, created_at INTEGER NOT NULL,
  UNIQUE (round_id, player_id), UNIQUE (round_id, entry_id), UNIQUE (round_id, email)
);
CREATE INDEX certificates_by_player ON certificates (player_id);
CREATE INDEX certificates_by_email ON certificates (email);
