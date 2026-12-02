-- 1. The computing scope of the skills catalogue: only skills with is_cs = TRUE are offered, searched and found in documents.
--    The scope itself is (re)computed by the catalogue importer at start-up (see CatalogImporter.syncScope), not typed in here.
ALTER TABLE skills ADD COLUMN is_cs BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX ix_skills_is_cs ON skills (is_cs);

-- 2. Accepting an allocation drafts a plan automatically; tasks remember who wrote them and whether they are extra work logged by the employee.
ALTER TABLE allocation_plans ADD COLUMN auto_generated BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE plan_tasks ADD COLUMN origin VARCHAR(10) NOT NULL DEFAULT 'EMPLOYEE';
ALTER TABLE plan_tasks ADD COLUMN is_extra BOOLEAN NOT NULL DEFAULT FALSE;
