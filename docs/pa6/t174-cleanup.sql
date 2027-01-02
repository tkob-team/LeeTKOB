-- T174: removes the red team and test data listed below from the deployment, and nothing else.
-- A trial run unless apply=1 is given: it does everything, prints the counts and rolls back.
--   psql -v ON_ERROR_STOP=1 -v apply=0 -f t174-cleanup.sql
-- Rows are named by id AND title, so a changed or unexpected row stops the script. Any failed
-- check raises an error; with ON_ERROR_STOP nothing is committed.
\set ON_ERROR_STOP on
\if :{?apply}
\else
  \set apply 0
\endif
begin;
set local lock_timeout = '10s';

create temp table gone_labs (id uuid primary key, title text, submissions int) on commit drop;
insert into gone_labs values
  ('0b7fa7a3-29f4-40c9-b595-f7eecc78040b', 'Sorting with merge sort (red team TV 07/12)', 6),
  ('1054a9e1-273d-4c13-a343-ef3c79999b21', 'D01 - Tong cac so - 20261207-155505', 7),
  ('4bc11a27-b43b-4bda-aead-6d5256073a26', 'grading-walk-1512 sort-merge', 3),
  ('168aaca6-a6a4-4c95-b463-c8d04e76bca4', '[test-ui3] PA3 walkthrough 2026-11-28 01:41', 7),
  ('6f1fe87d-122a-45c7-9051-cb791f2b0e9b', '[test] run3 2026-11-28 19:29', 3),
  ('752ad1b4-0840-4789-9b3d-e2573ce4f84a', '[test] run3 attacks', 12);
create temp table gone_classes (id uuid primary key, name text) on commit drop;
insert into gone_classes values
  ('33d7b719-41bd-4497-976b-3c505c6c6fe4', '[test] admin'),
  ('2e41d5b9-6129-48ba-ade7-63fe783a7269', '[test] run3');
create temp table gone_users (id uuid primary key, email text) on commit drop;
insert into gone_users values
  ('33673bdf-6b17-4502-aaa0-59f1de9f15e0', 'thu-ta@leetkob.test'),
  ('c02d1955-aba3-4a86-ab4a-11c5879bde86', 'thu-sv@leetkob.test');

create temp view counts as
  select 'users' as what, count(*) as n from users
  union all select 'classes', count(*) from classes
  union all select 'class_members', count(*) from class_members
  union all select 'class_tas', count(*) from class_tas
  union all select 'labs', count(*) from labs
  union all select 'submissions', count(*) from submissions
  union all select 'findings', count(*) from findings
  union all select 'finding_reviews', count(*) from finding_reviews
  union all select 'deduction_appeals', count(*) from deduction_appeals
  union all select 'grade_adjustments', count(*) from grade_adjustments;
create temp table before on commit drop as select * from counts;
-- Every row that must survive: the labs and submissions outside the list, with their class.
create temp table kept on commit drop as
  select l.id as lab, l.class_id, s.id as submission
  from labs l left join submissions s on s.lab_id = l.id
  where l.id not in (select id from gone_labs);

do $$
begin
  if (select count(*) from gone_labs g join labs l using (id, title)) <> 6
     or (select count(*) from gone_classes g join classes c using (id, name)) <> 2
     or (select count(*) from gone_users g join users u using (id, email)) <> 2 then
    raise exception 'a listed lab, class or account is missing or has another name';
  end if;
  if exists (select 1 from gone_labs g
             where g.submissions <> (select count(*) from submissions s where s.lab_id = g.id)) then
    raise exception 'a listed lab has other submissions than when the list was made';
  end if;
  if exists (select 1 from labs l join gone_labs g using (id) where l.published_at is not null) then
    raise exception 'a listed lab is published';
  end if;
  if exists (select 1 from labs l join gone_classes g on g.id = l.class_id) then
    raise exception 'a listed class has a lab';
  end if;
  if exists (select 1 from submissions s join gone_users g on g.id = s.student_id) then
    raise exception 'a listed account has submissions';
  end if;
end
$$;

-- The TA decisions of a lab are append-only; the one of a listed lab goes with its lab. The trigger
-- is off only inside this transaction, which holds a lock on the table until it ends.
alter table finding_reviews disable trigger finding_reviews_no_update_or_delete;
delete from submissions where lab_id in (select id from gone_labs);
alter table finding_reviews enable trigger finding_reviews_no_update_or_delete;
delete from labs where id in (select id from gone_labs);
delete from class_members where class_id in (select id from gone_classes) or user_id in (select id from gone_users);
delete from class_tas where class_id in (select id from gone_classes) or user_id in (select id from gone_users);
delete from classes where id in (select id from gone_classes);
delete from users where id in (select id from gone_users);

do $$
begin
  if exists (select lab, class_id, submission from kept
             except
             select l.id, l.class_id, s.id from labs l left join submissions s on s.lab_id = l.id) then
    raise exception 'a lab or submission outside the list is gone';
  end if;
  if (select tgenabled from pg_trigger where tgname = 'finding_reviews_no_update_or_delete') <> 'O' then
    raise exception 'the append-only trigger is still off';
  end if;
end
$$;

select b.what, b.n as before, c.n as after, b.n - c.n as removed
from before b join counts c using (what) order by b.what;

\if :apply
  commit;
  \echo T174: committed
\else
  rollback;
  \echo T174: trial run, rolled back
\endif
