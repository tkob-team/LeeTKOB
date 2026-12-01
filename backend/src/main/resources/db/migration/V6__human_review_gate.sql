-- Human review gate. FAQ-08 through FAQ-12 are captured in docs/contract/human-gate.md.

alter table labs add column published_at timestamptz;
alter table labs add column published_by uuid references users (id);
alter table labs add column review_sample_seed bigint not null
  default floor(random() * 9223372036854775807)::bigint;
alter table labs add column review_sampled_at timestamptz;
alter table labs add constraint labs_publication_pair
  check ((published_at is null) = (published_by is null));

create function reject_published_lab_mutation() returns trigger language plpgsql as $$
begin
  if old.published_at is not null
     and (new.published_at is distinct from old.published_at
       or new.published_by is distinct from old.published_by) then
    raise exception 'published labs cannot be unpublished or changed';
  end if;
  return new;
end
$$;

create trigger labs_publication_immutable
before update of published_at, published_by on labs
for each row execute function reject_published_lab_mutation();

alter table findings add column queued_for_review boolean not null default false;
alter table findings add column sampled_for_review boolean not null default false;
alter table findings add constraint findings_sample_is_queued
  check (not sampled_for_review or queued_for_review);
alter table findings add constraint findings_only_pass_is_sampled
  check (not sampled_for_review or verdict = 'pass');

-- Existing and future non-pass proposals always enter the gate. A pass enters only when sampled.
update findings set queued_for_review = true where verdict in ('violation', 'unsure');

create function sync_finding_review_queue() returns trigger language plpgsql as $$
begin
  if new.verdict in ('violation', 'unsure') then
    new.queued_for_review := true;
    new.sampled_for_review := false;
  elsif tg_op = 'INSERT' then
    new.queued_for_review := false;
    new.sampled_for_review := false;
  elsif new.verdict is distinct from old.verdict then
    new.queued_for_review := false;
    new.sampled_for_review := false;
  end if;
  return new;
end
$$;

create trigger findings_sync_review_queue
before insert or update of verdict on findings
for each row execute function sync_finding_review_queue();

-- Append-only audit. The latest row for a finding is its current TA decision.
create table finding_reviews (
  id uuid primary key,
  submission_id uuid not null,
  constraint_code varchar(8) not null,
  reviewer_id uuid not null references users (id),
  decision text not null check (decision in ('accept', 'reject', 'change')),
  proposed_verdict text not null check (proposed_verdict in ('pass', 'violation', 'unsure')),
  final_verdict text not null check (final_verdict in ('pass', 'violation')),
  evidence jsonb not null default '[]' check (jsonb_typeof(evidence) = 'array'),
  reason text not null check (length(trim(reason)) > 0),
  reviewed_at timestamptz not null default now(),
  foreign key (submission_id, constraint_code)
    references findings (submission_id, constraint_code) on delete cascade,
  check (final_verdict <> 'violation' or jsonb_array_length(evidence) > 0)
);

create index finding_reviews_latest_idx
  on finding_reviews (submission_id, constraint_code, reviewed_at desc, id desc);

create function reject_finding_review_mutation() returns trigger language plpgsql as $$
begin
  raise exception 'finding review events are append-only';
end
$$;

create trigger finding_reviews_no_update_or_delete
before update or delete on finding_reviews
for each row execute function reject_finding_review_mutation();
