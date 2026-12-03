CREATE TABLE semester_slot_schedule (
 semester_id BIGINT NOT NULL REFERENCES semester(id),
 phase VARCHAR(30) NOT NULL CHECK (phase IN ('FIRST_12_WEEKS','PAIRED_SLOTS')),
 slot INTEGER NOT NULL,
 starts_at TIME NOT NULL,
 ends_at TIME NOT NULL,
 departure_time TIME,
 arrival_time TIME,
 PRIMARY KEY (semester_id,phase,slot),
 CHECK (slot BETWEEN 1 AND 4 AND (phase<>'PAIRED_SLOTS' OR slot<=3)),
 CHECK (starts_at<ends_at),
 CHECK ((departure_time IS NULL AND arrival_time IS NULL) OR
        (departure_time IS NOT NULL AND arrival_time IS NOT NULL AND departure_time<arrival_time AND arrival_time<=starts_at))
);
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'FIRST_12_WEEKS',1,TIME '07:00:00',TIME '09:15:00' FROM semester;
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'FIRST_12_WEEKS',2,TIME '09:30:00',TIME '11:45:00' FROM semester;
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'FIRST_12_WEEKS',3,TIME '12:30:00',TIME '14:45:00' FROM semester;
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'FIRST_12_WEEKS',4,TIME '15:00:00',TIME '17:15:00' FROM semester;
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'PAIRED_SLOTS',1,TIME '07:00:00',TIME '10:00:00' FROM semester;
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'PAIRED_SLOTS',2,TIME '10:00:00',TIME '14:00:00' FROM semester;
INSERT INTO semester_slot_schedule(semester_id,phase,slot,starts_at,ends_at) SELECT id,'PAIRED_SLOTS',3,TIME '14:00:00',TIME '17:00:00' FROM semester;
