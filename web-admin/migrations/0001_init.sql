-- Times are milliseconds since 1970 UTC. Texts are JSON by language: {"en","ur","roman"}.

CREATE TABLE settings (id INTEGER PRIMARY KEY CHECK (id = 1), value TEXT NOT NULL, updated_at INTEGER NOT NULL);

-- state: open, locked (settings fixed, questions drawn), finished, cancelled, or skipped (the quiz was off).
-- config is null until the round is locked; a pinned round has its own from the start (local testing only).
CREATE TABLE rounds (
  id TEXT PRIMARY KEY, starts_at INTEGER NOT NULL, state TEXT NOT NULL, pinned INTEGER NOT NULL DEFAULT 0,
  config TEXT, questions TEXT, ends_at INTEGER, players INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL
);
CREATE INDEX rounds_by_start ON rounds (state, starts_at);

CREATE TABLE players (id TEXT PRIMARY KEY, email TEXT NOT NULL UNIQUE, name TEXT NOT NULL, created_at INTEGER NOT NULL, active_at INTEGER NOT NULL);
CREATE TABLE player_tokens (hash TEXT PRIMARY KEY, player_id TEXT NOT NULL, created_at INTEGER NOT NULL);
CREATE INDEX player_tokens_by_player ON player_tokens (player_id);

-- One entry for each email and for each phone in a round.
CREATE TABLE registrations (
  round_id TEXT NOT NULL, player_id TEXT NOT NULL, device TEXT NOT NULL, platform TEXT NOT NULL,
  enrolled INTEGER NOT NULL DEFAULT 0, told INTEGER NOT NULL DEFAULT 0, registered_at INTEGER NOT NULL,
  PRIMARY KEY (round_id, player_id), UNIQUE (round_id, device)
);
CREATE INDEX registrations_by_player ON registrations (player_id);

-- purpose: player or admin. Only a hash of the code is kept.
CREATE TABLE codes (purpose TEXT NOT NULL, email TEXT NOT NULL, hash TEXT NOT NULL, tries INTEGER NOT NULL DEFAULT 0, expires_at INTEGER NOT NULL, PRIMARY KEY (purpose, email));
CREATE TABLE hits (name TEXT PRIMARY KEY, n INTEGER NOT NULL, until INTEGER NOT NULL);

-- state: approved, waiting (needs approval) or off. options is a list of four texts; correct is a place in it.
-- languages: those in which the text and all four answers are written, like "en,roman".
CREATE TABLE questions (
  id TEXT PRIMARY KEY, chapter INTEGER NOT NULL, lesson TEXT, text TEXT NOT NULL, options TEXT NOT NULL, correct INTEGER NOT NULL, languages TEXT NOT NULL,
  state TEXT NOT NULL, asked INTEGER NOT NULL DEFAULT 0, answered_right INTEGER NOT NULL DEFAULT 0, used_at INTEGER,
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);

-- answers: one [choice, milliseconds] or null for each question; deleted after 30 days.
CREATE TABLE results (
  round_id TEXT NOT NULL, entry_id TEXT NOT NULL, player_id TEXT, key_hash TEXT, name TEXT NOT NULL, platform TEXT NOT NULL,
  registered INTEGER NOT NULL, enrolled INTEGER NOT NULL, points INTEGER NOT NULL, right_count INTEGER NOT NULL, missed INTEGER NOT NULL, total_ms INTEGER NOT NULL,
  place INTEGER, answers TEXT, PRIMARY KEY (round_id, entry_id)
);
CREATE INDEX results_by_player ON results (player_id);
CREATE INDEX results_by_key ON results (key_hash);

CREATE TABLE reports (id TEXT PRIMARY KEY, round_id TEXT NOT NULL, name TEXT NOT NULL, device TEXT NOT NULL, at INTEGER NOT NULL, UNIQUE (round_id, name, device));

-- state: invited, active or removed. A removed user stays, so that the history can name them.
CREATE TABLE admins (id TEXT PRIMARY KEY, name TEXT NOT NULL, email TEXT NOT NULL UNIQUE, state TEXT NOT NULL, invited_at INTEGER NOT NULL, signed_in_at INTEGER);
CREATE TABLE admin_sessions (hash TEXT PRIMARY KEY, admin_id TEXT NOT NULL, expires_at INTEGER NOT NULL);

-- What admins changed. A player is kept as an id, never by name or email, so deleting the player removes them here too.
CREATE TABLE changes (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, admin_id TEXT NOT NULL, text TEXT NOT NULL, player_id TEXT);

-- Emails kept instead of sent, only when ENVIRONMENT is local or test.
CREATE TABLE local_mail (id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, recipient TEXT NOT NULL, subject TEXT NOT NULL, body TEXT NOT NULL);
