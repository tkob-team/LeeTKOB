-- T104: a TA edits constraints (FAQ-07). Every edit is kept, and so is what it cancels.

-- Append-only history. The latest edit after opens_at is the date the statement shows.
create table constraint_edits (
  id uuid primary key,
  lab_id uuid not null references labs (id),
  constraint_code varchar(8) not null,
  action text not null check (action in ('add', 'change', 'delete')),
  old_text text,
  old_deduction numeric(4, 2),
  new_text text,
  new_deduction numeric(4, 2),
  editor_id uuid not null references users (id),
  edited_at timestamptz not null default clock_timestamp(),
  check ((action = 'add') = (old_text is null)),
  check ((action = 'delete') = (new_text is null)),
  check ((old_text is null) = (old_deduction is null)),
  check ((new_text is null) = (new_deduction is null))
);

create index constraint_edits_lab_idx on constraint_edits (lab_id, edited_at, id);

-- Proposals of the checker and decisions of TAs that an edit cancelled, as they were.
create table cancelled_findings (
  edit_id uuid not null references constraint_edits (id),
  submission_id uuid not null references submissions (id) on delete cascade,
  constraint_code varchar(8) not null,
  verdict text not null,
  source text not null,
  evidence jsonb not null,
  reason text not null,
  unsure_cause text,
  model_call_id uuid references model_calls (id),
  created_at timestamptz not null,
  primary key (edit_id, submission_id, constraint_code)
);

create table cancelled_finding_reviews (
  id uuid primary key,
  edit_id uuid not null references constraint_edits (id),
  submission_id uuid not null references submissions (id) on delete cascade,
  constraint_code varchar(8) not null,
  reviewer_id uuid not null references users (id),
  decision text not null,
  proposed_verdict text not null,
  final_verdict text not null,
  evidence jsonb not null,
  reason text not null,
  reviewed_at timestamptz not null
);

create function reject_constraint_edit_mutation() returns trigger language plpgsql as $$
begin
  raise exception 'constraint edits are append-only';
end
$$;

create trigger constraint_edits_no_update_or_delete
before update or delete on constraint_edits
for each row execute function reject_constraint_edit_mutation();

-- A TA decision still cannot be changed or deleted, with one exception: it may leave
-- finding_reviews once the same decision is stored in cancelled_finding_reviews.
create or replace function reject_finding_review_mutation() returns trigger language plpgsql as $$
begin
  if tg_op = 'DELETE' and exists (
    select 1 from cancelled_finding_reviews c
    where c.id = old.id and c.submission_id = old.submission_id
      and c.constraint_code = old.constraint_code and c.final_verdict = old.final_verdict
  ) then
    return old;
  end if;
  raise exception 'finding review events are append-only';
end
$$;
