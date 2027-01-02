-- T147: the student number (MSSV) a student gives when registering. Older accounts have none.
alter table users add column student_code text unique
  check (student_code ~ '^[0-9A-Z]{5,20}$');
