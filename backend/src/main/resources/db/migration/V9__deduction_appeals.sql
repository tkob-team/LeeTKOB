-- T106: creation and resolution are immutable audit events; one terminal outcome per pair.
-- V8 is reserved for the per-lab cost cap in tracker T135.
create table deduction_appeals (
  id uuid primary key,
  submission_id uuid not null,
  constraint_code varchar(8) not null,
  student_id uuid not null references users (id),
  reason text not null check (length(trim(reason)) between 1 and 2000),
  created_at timestamptz not null default clock_timestamp(),
  unique (submission_id, constraint_code),
  foreign key (submission_id, constraint_code)
    references findings (submission_id, constraint_code)
);

create table appeal_resolutions (
  appeal_id uuid primary key references deduction_appeals (id),
  reviewer_id uuid not null references users (id),
  decision text not null check (decision in ('accept', 'reject')),
  reason text not null check (length(trim(reason)) between 1 and 2000),
  resolved_at timestamptz not null default clock_timestamp()
);

create function reject_appeal_mutation() returns trigger language plpgsql as $$
begin
  raise exception 'appeal events are append-only';
end
$$;

create trigger deduction_appeals_no_update_or_delete
before update or delete on deduction_appeals
for each row execute function reject_appeal_mutation();

create trigger appeal_resolutions_no_update_or_delete
before update or delete on appeal_resolutions
for each row execute function reject_appeal_mutation();
