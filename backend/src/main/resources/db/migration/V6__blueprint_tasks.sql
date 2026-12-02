-- Tasks drafted from the project blueprint remember which phase of the project they belong to and the reference links that help with them.
ALTER TABLE plan_tasks ADD COLUMN phase VARCHAR(20) NULL;
ALTER TABLE plan_tasks ADD COLUMN sources TEXT NULL;
