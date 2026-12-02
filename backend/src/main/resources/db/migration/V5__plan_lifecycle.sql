-- The plan now has a lifecycle that ends: COMPLETED (the employer completed the project) or CANCELLED (the allocation was cancelled).
-- allocation_plans.status is a VARCHAR(20), so the two new values need no schema change. closed_at records when the plan was closed.
ALTER TABLE allocation_plans ADD COLUMN closed_at DATETIME(6) NULL;

-- Append-only history of everything that happens to a plan: who, what, when, from which status to which. The application only ever inserts
-- into this table (there is no update or delete path), and rows disappear only with their allocation.
CREATE TABLE plan_status_events (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  allocation_id BIGINT NOT NULL,
  event VARCHAR(30) NOT NULL,
  from_status VARCHAR(20) NULL,
  to_status VARCHAR(20) NOT NULL,
  actor_id BIGINT NULL,
  actor_role VARCHAR(10) NOT NULL,
  note VARCHAR(500) NULL,
  revision INT NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_pse_alloc FOREIGN KEY (allocation_id) REFERENCES allocations(id) ON DELETE CASCADE,
  CONSTRAINT fk_pse_actor FOREIGN KEY (actor_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX ix_pse_alloc ON plan_status_events (allocation_id, id);

-- Plans that already exist get a first history row, so the history of an older plan does not start in the middle of its life.
INSERT INTO plan_status_events (allocation_id, event, from_status, to_status, actor_id, actor_role, note, revision, created_at)
SELECT p.allocation_id, 'history_started', NULL, p.status, NULL, 'SYSTEM', 'Plan existed before history was recorded', p.revision, p.updated_at FROM allocation_plans p;

-- Plans of allocations that already ended are closed to match.
UPDATE allocation_plans p JOIN allocations a ON a.id = p.allocation_id
   SET p.status = 'COMPLETED', p.closed_at = COALESCE(a.responded_at, p.updated_at) WHERE a.status = 'COMPLETED';
UPDATE allocation_plans p JOIN allocations a ON a.id = p.allocation_id
   SET p.status = 'CANCELLED', p.closed_at = COALESCE(a.responded_at, p.updated_at) WHERE a.status = 'CANCELLED';
