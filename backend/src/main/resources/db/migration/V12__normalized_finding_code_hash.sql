-- T152: cache model verdicts for comment/spacing edits that preserve code and evidence lines.
-- Nullable for old findings and workers; their exact-code lookup still uses the V7 index.
alter table findings add column normalized_code_sha256 text;

create index findings_normalized_reuse_idx
  on findings (constraint_code, normalized_code_sha256, constraint_text_sha256)
  where source = 'model' and normalized_code_sha256 is not null;
