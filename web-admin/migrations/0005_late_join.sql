-- The position of the first question a player got: more than 0 for someone who joined while the round was running.
ALTER TABLE results ADD COLUMN first INTEGER NOT NULL DEFAULT 0;
