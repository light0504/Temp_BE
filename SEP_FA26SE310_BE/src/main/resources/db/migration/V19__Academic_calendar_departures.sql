CREATE TABLE academic_schedule_settings (
 id INTEGER PRIMARY KEY CHECK (id=1),
 arrival_buffer_minutes INTEGER NOT NULL CHECK (arrival_buffer_minutes BETWEEN 0 AND 180)
);
INSERT INTO academic_schedule_settings(id,arrival_buffer_minutes) VALUES (1,15);
ALTER TABLE trip ADD COLUMN slot_label VARCHAR(50);
ALTER TABLE trip ADD COLUMN class_starts_at TIMESTAMP;
ALTER TABLE trip ADD COLUMN class_ends_at TIMESTAMP;
ALTER TABLE trip_recurrence ALTER COLUMN departure_time DROP NOT NULL;
