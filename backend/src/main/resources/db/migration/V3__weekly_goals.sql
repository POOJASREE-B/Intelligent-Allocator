-- Weekly goals: the employer sets what a week of an accepted allocation must achieve (by hand or from the planner's explained proposal);
-- the employee's daily tasks are linked to a goal, so progress is measured against what was asked.
CREATE TABLE weekly_goals (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  allocation_id BIGINT NOT NULL,
  week_start DATE NOT NULL,
  position INT NOT NULL DEFAULT 0,
  title VARCHAR(200) NOT NULL,
  description TEXT NOT NULL,
  requirement_id BIGINT,
  target_minutes INT NOT NULL,
  source VARCHAR(10) NOT NULL DEFAULT 'EMPLOYER',
  rationale TEXT,
  created_by BIGINT,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_wg_alloc FOREIGN KEY (allocation_id) REFERENCES allocations(id) ON DELETE CASCADE,
  CONSTRAINT fk_wg_req FOREIGN KEY (requirement_id) REFERENCES problem_requirements(id) ON DELETE SET NULL,
  CONSTRAINT fk_wg_user FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL,
  INDEX ix_wg_alloc_week (allocation_id, week_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE plan_tasks ADD COLUMN weekly_goal_id BIGINT NULL;
ALTER TABLE plan_tasks ADD COLUMN rationale TEXT NULL;
ALTER TABLE plan_tasks ADD CONSTRAINT fk_task_goal FOREIGN KEY (weekly_goal_id) REFERENCES weekly_goals(id) ON DELETE SET NULL;
