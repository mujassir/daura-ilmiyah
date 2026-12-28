-- Emails an admin put on the auto-approve list. Whoever confirms one of them and registers is enrolled a minute later.
CREATE TABLE auto_approve (email TEXT PRIMARY KEY, added_at INTEGER NOT NULL, admin_id TEXT NOT NULL);
-- When a registration is approved by itself. Null when nothing is waiting.
ALTER TABLE registrations ADD COLUMN approve_at INTEGER;
CREATE INDEX registrations_waiting ON registrations (approve_at) WHERE approve_at IS NOT NULL;
-- Players an admin took out of a quiz's prize round, or removed from the quiz: never approved automatically for it again.
-- Apart from the registration, which is gone when they cancel. An admin's own Enroll ends it.
CREATE TABLE kept_out (round_id TEXT NOT NULL, player_id TEXT NOT NULL, PRIMARY KEY (round_id, player_id));
