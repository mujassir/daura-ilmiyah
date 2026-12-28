-- plan: a quiz's own title, date, time, time zone, limits and languages, as JSON, so that several can be planned.
-- Null only for test rounds. When a quiz is locked, its config is made from this.
ALTER TABLE rounds ADD COLUMN plan TEXT;
-- What was planned or cancelled before had the common settings.
UPDATE rounds SET plan = (SELECT json_remove(value, '$.on', '$.rules') FROM settings WHERE id = 1) WHERE pinned = 0 AND state IN ('open', 'cancelled');
