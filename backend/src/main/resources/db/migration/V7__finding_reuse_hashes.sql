-- T91a: a model verdict is reused for the same original code and the same constraint text in
-- the same lab. Both hashes are SHA-256 hex written by the checker worker; findings written
-- before this migration have none and are never reused.
alter table findings add column code_sha256 text;
alter table findings add column constraint_text_sha256 text;

create index findings_reuse_idx
  on findings (constraint_code, code_sha256, constraint_text_sha256)
  where source = 'model' and code_sha256 is not null;
