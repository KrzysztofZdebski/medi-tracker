-- Columns that were written but never read.
ALTER TABLE sessions DROP COLUMN created_at;
ALTER TABLE sessions DROP COLUMN last_used_at;
ALTER TABLE backups DROP COLUMN updated_at;
