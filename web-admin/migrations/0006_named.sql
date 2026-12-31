-- Who enrolled for a quiz with a name only, to just play. One for each phone in a round. They are no players: nothing links them to an email.
CREATE TABLE named (
  round_id TEXT NOT NULL, device TEXT NOT NULL, name TEXT NOT NULL, platform TEXT NOT NULL, at INTEGER NOT NULL,
  PRIMARY KEY (round_id, device)
);
