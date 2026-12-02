-- The learned layer of the ranker: models fitted to accept / decline outcomes (see recommender/ranker/learned.py).
-- A row is kept even when the gates rejected the model (selected = FALSE) so the decision and its evidence can be shown.
CREATE TABLE ranker_models (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  source VARCHAR(40) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  selected BOOLEAN NOT NULL DEFAULT FALSE,
  n_outcomes INT NOT NULL DEFAULT 0,
  payload JSON NOT NULL,
  created_at DATETIME(6) NOT NULL,
  INDEX ix_ranker_active (active, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
