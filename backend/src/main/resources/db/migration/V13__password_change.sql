-- T148: temporary passwords must be replaced, and a new password ends the older sessions.
-- Existing accounts keep their password and their sessions: false, and no lower bound.
alter table users add column must_change_password boolean not null default false;
-- Tokens issued before this time are refused; null accepts every token that has not expired.
alter table users add column tokens_valid_after timestamptz;
