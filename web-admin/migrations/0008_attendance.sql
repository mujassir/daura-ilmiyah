-- The association's own certificate of attendance: a PDF that an admin adds to a quiz. It has signatures and a stamp, so it is only here,
-- never in the repository or in public/. Kept as base64, as the page sends it.
CREATE TABLE attendance_designs (round_id TEXT PRIMARY KEY, pdf TEXT NOT NULL, added_at INTEGER NOT NULL);
-- The name as it is written in Arabic, for its Arabic line. Without one, both lines have the same name.
ALTER TABLE certificates ADD COLUMN arabic_name TEXT;
