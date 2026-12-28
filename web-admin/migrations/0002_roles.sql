-- role: system_admin, admin (everything except other system admins) or editor (everything except users).
ALTER TABLE admins ADD COLUMN role TEXT NOT NULL DEFAULT 'editor';
-- Whoever was first, from before there were roles.
UPDATE admins SET role = 'system_admin' WHERE id = (SELECT id FROM admins ORDER BY invited_at LIMIT 1);
