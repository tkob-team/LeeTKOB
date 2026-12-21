-- T107: each explicit correction preserves the previous grade and its justification.
create table grade_adjustments (
  id bigint generated always as identity primary key,
  submission_id uuid not null references submissions (id),
  reviewer_id uuid not null references users (id),
  previous_score numeric(4, 2) not null check (previous_score between 0 and 10),
  score numeric(4, 2) not null check (score between 0 and 10),
  reason text not null check (length(trim(reason)) between 1 and 2000),
  adjusted_at timestamptz not null default clock_timestamp()
);

create index grade_adjustments_latest_idx on grade_adjustments (submission_id, id desc);

create trigger grade_adjustments_no_update_or_delete
before update or delete on grade_adjustments
for each row execute function reject_appeal_mutation();
