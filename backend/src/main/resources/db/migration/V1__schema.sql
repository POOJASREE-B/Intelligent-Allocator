-- Intelligent Allocator schema (MySQL 8, InnoDB, utf8mb4). Owned by Flyway: never edit an applied migration, add a new Vn.

CREATE TABLE users (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  role VARCHAR(20) NOT NULL,
  full_name VARCHAR(120) NOT NULL,
  company VARCHAR(160),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(6) NOT NULL,
  token_version INT NOT NULL DEFAULT 0,
  last_login_at DATETIME(6),
  password_changed_at DATETIME(6),
  totp_secret_enc VARCHAR(255),
  totp_enabled_at DATETIME(6),
  totp_last_step BIGINT,
  CONSTRAINT uq_users_email UNIQUE (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE refresh_tokens (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  token_hash VARCHAR(64) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  revoked BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uq_refresh_hash UNIQUE (token_hash),
  CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  INDEX ix_refresh_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE skills (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  label VARCHAR(255) NOT NULL,
  label_key VARCHAR(255) NOT NULL,
  kind VARCHAR(20) NOT NULL,
  category VARCHAR(255),
  description TEXT,
  esco_uri VARCHAR(120),
  onet_key VARCHAR(255),
  reuse_level VARCHAR(40),
  is_hot BOOLEAN NOT NULL DEFAULT FALSE,
  popularity INT NOT NULL DEFAULT 0,
  CONSTRAINT uq_skills_esco UNIQUE (esco_uri),
  INDEX ix_skills_label_key (label_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE skill_aliases (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  skill_id BIGINT NOT NULL,
  alias VARCHAR(255) NOT NULL,
  alias_key VARCHAR(255) NOT NULL,
  CONSTRAINT fk_alias_skill FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE CASCADE,
  INDEX ix_alias_skill (skill_id),
  INDEX ix_alias_key (alias_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE skill_relations (
  skill_id BIGINT NOT NULL,
  related_id BIGINT NOT NULL,
  strength DOUBLE NOT NULL,
  source VARCHAR(30) NOT NULL,
  PRIMARY KEY (skill_id, related_id),
  CONSTRAINT fk_rel_skill FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE CASCADE,
  CONSTRAINT fk_rel_related FOREIGN KEY (related_id) REFERENCES skills(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE catalog_meta (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  dataset VARCHAR(60) NOT NULL,
  version VARCHAR(60) NOT NULL,
  source_file VARCHAR(255) NOT NULL,
  sha256 VARCHAR(64) NOT NULL,
  license VARCHAR(120) NOT NULL,
  record_count INT NOT NULL,
  imported_at DATETIME(6) NOT NULL,
  CONSTRAINT uq_catalog_dataset UNIQUE (dataset)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE employee_profiles (
  user_id BIGINT PRIMARY KEY,
  headline VARCHAR(200),
  bio TEXT,
  location VARCHAR(120),
  years_experience DOUBLE,
  interests JSON,
  weekly_capacity_hours SMALLINT NOT NULL DEFAULT 40,
  available_from DATE,
  open_to_work BOOLEAN NOT NULL DEFAULT TRUE,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_profile_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE employee_skills (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  employee_id BIGINT NOT NULL,
  skill_id BIGINT,
  label VARCHAR(255) NOT NULL,
  label_key VARCHAR(255) NOT NULL,
  level SMALLINT NOT NULL,
  level_input VARCHAR(80),
  years DOUBLE,
  notes VARCHAR(500),
  level_assumed BOOLEAN NOT NULL DEFAULT FALSE,
  from_document BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uq_employee_skill_label UNIQUE (employee_id, label_key),
  CONSTRAINT fk_es_employee FOREIGN KEY (employee_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_es_skill FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE SET NULL,
  INDEX ix_es_skill (skill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE documents (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  employee_id BIGINT NOT NULL,
  employee_skill_id BIGINT,
  kind VARCHAR(20) NOT NULL,
  title VARCHAR(200) NOT NULL,
  original_filename VARCHAR(255) NOT NULL,
  content_type VARCHAR(120) NOT NULL,
  size_bytes INT NOT NULL,
  sha256 VARCHAR(64) NOT NULL,
  storage_name VARCHAR(80) NOT NULL,
  extracted_text MEDIUMTEXT,
  extraction_status VARCHAR(20) NOT NULL,
  shared_with_employers BOOLEAN NOT NULL DEFAULT TRUE,
  uploaded_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_doc_employee FOREIGN KEY (employee_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_doc_skill FOREIGN KEY (employee_skill_id) REFERENCES employee_skills(id) ON DELETE SET NULL,
  INDEX ix_doc_employee (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE document_skill_mentions (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  document_id BIGINT NOT NULL,
  skill_id BIGINT NOT NULL,
  mention VARCHAR(255) NOT NULL,
  occurrences INT NOT NULL DEFAULT 1,
  CONSTRAINT uq_document_skill UNIQUE (document_id, skill_id),
  CONSTRAINT fk_dsm_doc FOREIGN KEY (document_id) REFERENCES documents(id) ON DELETE CASCADE,
  CONSTRAINT fk_dsm_skill FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE problems (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  employer_id BIGINT NOT NULL,
  title VARCHAR(200) NOT NULL,
  description TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
  team_size SMALLINT NOT NULL DEFAULT 1,
  hours_per_week SMALLINT NOT NULL DEFAULT 20,
  start_date DATE,
  end_date DATE,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_problem_employer FOREIGN KEY (employer_id) REFERENCES users(id) ON DELETE CASCADE,
  INDEX ix_problem_employer (employer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE problem_requirements (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  problem_id BIGINT NOT NULL,
  skill_id BIGINT,
  label VARCHAR(255) NOT NULL,
  importance VARCHAR(10) NOT NULL DEFAULT 'MUST',
  min_level SMALLINT NOT NULL DEFAULT 3,
  CONSTRAINT fk_req_problem FOREIGN KEY (problem_id) REFERENCES problems(id) ON DELETE CASCADE,
  CONSTRAINT fk_req_skill FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE SET NULL,
  INDEX ix_req_problem (problem_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE allocations (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  problem_id BIGINT NOT NULL,
  employee_id BIGINT NOT NULL,
  hours_per_week SMALLINT NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE,
  status VARCHAR(20) NOT NULL DEFAULT 'PROPOSED',
  match_score DOUBLE,
  explanation JSON,
  created_at DATETIME(6) NOT NULL,
  responded_at DATETIME(6),
  CONSTRAINT fk_alloc_problem FOREIGN KEY (problem_id) REFERENCES problems(id) ON DELETE CASCADE,
  CONSTRAINT fk_alloc_employee FOREIGN KEY (employee_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT ck_alloc_hours CHECK (hours_per_week BETWEEN 1 AND 80),
  INDEX ix_alloc_problem (problem_id),
  INDEX ix_alloc_employee_status (employee_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE allocation_plans (
  allocation_id BIGINT PRIMARY KEY,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  submitted_at DATETIME(6),
  reviewed_at DATETIME(6),
  reviewer_id BIGINT,
  reviewer_comment TEXT,
  approved_at DATETIME(6),
  approved_digest VARCHAR(64),
  revision INT NOT NULL DEFAULT 0,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_plan_alloc FOREIGN KEY (allocation_id) REFERENCES allocations(id) ON DELETE CASCADE,
  CONSTRAINT fk_plan_reviewer FOREIGN KEY (reviewer_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plan_tasks (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  allocation_id BIGINT NOT NULL,
  title VARCHAR(200) NOT NULL,
  description TEXT NOT NULL,
  planned_date DATE,
  estimated_minutes SMALLINT NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'TODO',
  completed_at DATETIME(6),
  actual_minutes SMALLINT,
  completion_note TEXT,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_task_alloc FOREIGN KEY (allocation_id) REFERENCES allocations(id) ON DELETE CASCADE,
  INDEX ix_plan_task_alloc_date (allocation_id, planned_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE task_comments (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  task_id BIGINT NOT NULL,
  allocation_id BIGINT NOT NULL,
  author_id BIGINT NOT NULL,
  body VARCHAR(1000) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_tc_task FOREIGN KEY (task_id) REFERENCES plan_tasks(id) ON DELETE CASCADE,
  CONSTRAINT fk_tc_alloc FOREIGN KEY (allocation_id) REFERENCES allocations(id) ON DELETE CASCADE,
  CONSTRAINT fk_tc_author FOREIGN KEY (author_id) REFERENCES users(id) ON DELETE CASCADE,
  INDEX ix_task_comment_task (task_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE notifications (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  kind VARCHAR(40) NOT NULL,
  title VARCHAR(200) NOT NULL,
  body VARCHAR(500),
  link VARCHAR(200),
  created_at DATETIME(6) NOT NULL,
  read_at DATETIME(6),
  CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  INDEX ix_notification_user_created (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- No foreign key on actor_id on purpose: the record must outlive the account.
CREATE TABLE audit_logs (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  created_at DATETIME(6) NOT NULL,
  actor_id BIGINT,
  actor_email VARCHAR(254),
  actor_role VARCHAR(20),
  action VARCHAR(60) NOT NULL,
  outcome VARCHAR(12) NOT NULL DEFAULT 'ok',
  target_type VARCHAR(30),
  target_id BIGINT,
  ip VARCHAR(64),
  request_id VARCHAR(64),
  detail JSON,
  INDEX ix_audit_created (created_at),
  INDEX ix_audit_action (action),
  INDEX ix_audit_actor_created (actor_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE password_reset_tokens (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  token_hash VARCHAR(64) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6),
  created_at DATETIME(6) NOT NULL,
  CONSTRAINT uq_reset_hash UNIQUE (token_hash),
  CONSTRAINT fk_reset_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  INDEX ix_reset_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE auth_attempts (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  attempt_key VARCHAR(64) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  INDEX ix_attempt_key (attempt_key),
  INDEX ix_attempt_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE mfa_recovery_codes (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  code_hash VARCHAR(64) NOT NULL,
  used_at DATETIME(6),
  CONSTRAINT fk_mfa_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  INDEX ix_mfa_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
