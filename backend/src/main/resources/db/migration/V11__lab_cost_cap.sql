-- T135 (G4): the TA's own model cost cap for one lab, in USD. Null keeps the formula of
-- docs/pa4/cost-cap.md; 0 means the lab never calls the model. Nullable and without a default,
-- so the previously deployed application keeps working on this schema.
alter table labs
  add column cost_cap_usd numeric(6, 4) check (cost_cap_usd between 0 and 10);
