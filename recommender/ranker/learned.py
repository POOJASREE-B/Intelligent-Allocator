"""The learned layer: weights fitted to real accept / decline decisions, adopted only when the data earns it.

Why this exists
  The fixed weights in weights.json are design priors. Once employees have answered enough requests, the system has labelled data: the
  15 measurements that were shown for each suggested person (saved with the allocation) and whether that person accepted (1) or declined (0).
  This module fits an L2-regularised, sign-constrained logistic regression to them, tests it, and says whether it may replace the priors.

What is validated, and how
  * Stratified k-fold cross-validation over the outcomes. For every fold the model is fitted on the other folds only.
  * Gate 1 (it learned something): its held-out log-loss must beat a no-information baseline (the training folds' accept rate) with a
    one-sided 1% t-test across folds. 1%, not 5%, because the regularisation strength C was picked on the same folds from a grid of 5.
  * Gate 2 (it is not worse than what it replaces): its held-out AUC, fold by fold, must not be significantly below the AUC of the design
    priors on the same folds (one-sided 5% t-test on the paired differences).
  Fewer than MIN_OUTCOMES decisions, or fewer than MIN_PER_CLASS of either kind, means no model is fitted at all.

What is NOT solved, and cannot be from this data
  * Selection bias: only people an employer chose to ask are ever observed, so the model learns "who accepts among those asked", not "who
    would be best". It is biased toward whoever employers already pick.
  * Employees decline for reasons unrelated to fit (a holiday, a bad week). That is noise in the label, not a signal about skills.
  * The score of a learned model is an estimated probability of ACCEPTING. That is a different thing from "best fit", and the model card
    says so.
  * Sign constraints are domain knowledge, not tuning: more matching skills can never make someone a worse fit and a missing must-have can
    never make them a better one. Without them correlated measurements get weights of the wrong sign.
"""
from __future__ import annotations

import math
import statistics
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any

import numpy as np

C_GRID = (0.01, 0.1, 1.0, 10.0, 100.0)
MIN_OUTCOMES = 20
MIN_PER_CLASS = 5
MAX_ROWS = 100_000
GAIN_ALPHA = 0.01              # one-sided level of gate 1
NON_INFERIORITY_ALPHA = 0.05   # one-sided level of gate 2


class TrainingError(ValueError):
    """The training request is malformed (answered with 422)."""


@dataclass
class LearnedModel:
    names: list[str]
    mean: list[float]
    scale: list[float]
    coef: list[float]
    intercept: float
    meta: dict = field(default_factory=dict)

    @property
    def selected(self) -> bool:
        return bool(self.meta.get("selected"))

    def standardise(self, values: dict[str, float | None]) -> list[float]:
        """Missing measurements (None) count as the training average, so they push the score neither up nor down."""
        out = []
        for name, mu, sd in zip(self.names, self.mean, self.scale):
            v = values.get(name)
            out.append(0.0 if v is None else (float(v) - mu) / sd)
        return out

    def predict(self, values: dict[str, float | None]) -> float:
        z = self.intercept + sum(w * x for w, x in zip(self.coef, self.standardise(values)))
        return 1.0 / (1.0 + math.exp(-max(-30.0, min(30.0, z))))

    def contributions(self, values: dict[str, float | None]) -> dict[str, float]:
        """Each measurement's push on the log-odds of accepting, relative to an average training row."""
        return {n: w * x for n, w, x in zip(self.names, self.coef, self.standardise(values))}

    def weights(self) -> dict[str, float]:
        return {n: round(w, 4) for n, w in zip(self.names, self.coef)}

    def to_json(self) -> dict:
        return {"names": self.names, "mean": self.mean, "scale": self.scale, "coef": self.coef, "intercept": self.intercept, "meta": self.meta}

    @staticmethod
    def from_json(payload: Any, names: list[str]) -> "LearnedModel":
        """Validates everything: this comes over HTTP, and a malformed model must never reach the scoring code."""
        if not isinstance(payload, dict):
            raise TrainingError("model must be an object")
        if payload.get("names") != names:
            raise TrainingError("model was trained for a different feature set")
        arrays = {}
        for key in ("mean", "scale", "coef"):
            raw = payload.get(key)
            if not isinstance(raw, list) or len(raw) != len(names) or any(isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v) for v in raw):
                raise TrainingError(f"model.{key} must be {len(names)} finite numbers")
            arrays[key] = [float(v) for v in raw]
        if any(s <= 0 for s in arrays["scale"]):
            raise TrainingError("model.scale must be positive")
        intercept = payload.get("intercept")
        if isinstance(intercept, bool) or not isinstance(intercept, (int, float)) or not math.isfinite(intercept):
            raise TrainingError("model.intercept must be a finite number")
        meta = payload.get("meta") if isinstance(payload.get("meta"), dict) else {}
        return LearnedModel(list(names), arrays["mean"], arrays["scale"], arrays["coef"], float(intercept), meta)


# ------------------------------------------------------------------------------------------------------------ fitting
def fit(X: np.ndarray, y: np.ndarray, signs: np.ndarray, C: float, class_weight: str | None = None) -> LearnedModel:
    """L2-regularised logistic regression with sign-constrained weights (L-BFGS-B):
    minimise  C * sum_i w_i * logloss_i  +  0.5 * ||weights||^2   (the intercept is not penalised).
    A measurement that never varies has a standardised value of 0 everywhere, so its weight stays 0."""
    from scipy.optimize import minimize

    k = X.shape[1]
    mean = X.mean(axis=0)
    scale = X.std(axis=0)
    scale[scale < 1e-9] = 1.0
    Z = (X - mean) / scale
    sample = np.ones(len(y))
    if class_weight == "balanced":
        for cls in (0, 1):
            m = y == cls
            if m.any():
                sample[m] *= len(y) / (2.0 * m.sum())
    ys = np.where(y == 1, 1.0, -1.0)

    def objective(theta):
        w, b = theta[:k], theta[k]
        margin = ys * (Z @ w + b)
        value = C * np.sum(sample * np.logaddexp(0.0, -margin)) + 0.5 * np.dot(w, w)
        dmargin = -ys / (1.0 + np.exp(np.clip(margin, -500, 500)))
        grad = np.append(C * (Z.T @ (sample * dmargin)) + w, C * np.sum(sample * dmargin))
        return value, grad

    bounds = [(0, None) if s > 0 else (None, 0) for s in signs] + [(None, None)]
    result = minimize(objective, np.zeros(k + 1), jac=True, method="L-BFGS-B", bounds=bounds, options={"maxiter": 500})
    return LearnedModel([], mean.tolist(), scale.tolist(), result.x[:k].tolist(), float(result.x[k]))


def _logits(model: LearnedModel, X: np.ndarray) -> np.ndarray:
    return ((X - np.array(model.mean)) / np.array(model.scale)) @ np.array(model.coef) + model.intercept


def _log_loss(y: np.ndarray, p: np.ndarray) -> float:
    p = np.clip(p, 1e-6, 1 - 1e-6)
    return float(-np.mean(y * np.log(p) + (1 - y) * np.log(1 - p)))


def auc(score: np.ndarray, y: np.ndarray) -> float:
    """Probability that a random accepter is scored above a random decliner (ties count half). Rank-based, no sklearn needed."""
    pos, neg = score[y == 1], score[y == 0]
    if len(pos) == 0 or len(neg) == 0:
        return float("nan")
    order = np.argsort(np.concatenate([pos, neg]), kind="mergesort")
    ranks = np.empty(len(order))
    combined = np.concatenate([pos, neg])[order]
    i = 0
    while i < len(combined):                       # average ranks over ties
        j = i
        while j + 1 < len(combined) and combined[j + 1] == combined[i]:
            j += 1
        ranks[order[i:j + 1]] = (i + j) / 2.0 + 1.0
        i = j + 1
    return float((ranks[: len(pos)].sum() - len(pos) * (len(pos) + 1) / 2.0) / (len(pos) * len(neg)))


def _t_quantile(level: float, df: int) -> float:
    from scipy.stats import t as student_t

    return float(student_t.ppf(level, df))


def _stratified_folds(y: np.ndarray, k: int, seed: int = 0) -> list[tuple[np.ndarray, np.ndarray]]:
    rng = np.random.default_rng(seed)
    fold_of = np.empty(len(y), dtype=int)
    for cls in (0, 1):
        idx = np.flatnonzero(y == cls)
        rng.shuffle(idx)
        fold_of[idx] = np.arange(len(idx)) % k
    return [(np.flatnonzero(fold_of != f), np.flatnonzero(fold_of == f)) for f in range(k)]


def _prior_score(X: np.ndarray, names: list[str], priors: dict[str, float]) -> np.ndarray:
    return X @ np.array([priors.get(n, 0.0) for n in names])


def train(rows: list[dict], names: list[str], priors: dict[str, float]) -> tuple[LearnedModel | None, dict]:
    """rows: [{"features": {name: value or None}, "label": 0|1}]. Returns (model or None, report).
    The model is returned even when the gates reject it (meta.selected = False) so the decision and its evidence can be shown."""
    if len(rows) > MAX_ROWS:
        raise TrainingError(f"at most {MAX_ROWS} rows")
    xs, ys = [], []
    for i, row in enumerate(rows):
        if not isinstance(row, dict) or not isinstance(row.get("features"), dict) or row.get("label") not in (0, 1) or isinstance(row.get("label"), bool):
            raise TrainingError(f"rows[{i}] must be {{features: {{...}}, label: 0 or 1}}")
        vector = []
        for n in names:
            v = row["features"].get(n)
            if v is None:
                vector.append(float("nan"))
            elif isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v) or v < -1e6 or v > 1e6:
                raise TrainingError(f"rows[{i}].features.{n} must be a finite number")
            else:
                vector.append(float(v))
        xs.append(vector)
        ys.append(int(row["label"]))
    y = np.array(ys, dtype=int)
    n = len(y)
    positives = int(y.sum())
    smallest = min(positives, n - positives)
    if n < MIN_OUTCOMES or smallest < MIN_PER_CLASS:
        return None, {"trained": False, "reason": f"needs at least {MIN_OUTCOMES} decisions with at least {MIN_PER_CLASS} accepted and {MIN_PER_CLASS} declined; "
                                                  f"there are {n} ({positives} accepted, {n - positives} declined)",
                      "outcomes": n, "accepted": positives, "declined": n - positives}
    X = np.array(xs, dtype=float).reshape(n, len(names))
    column_mean = np.array([0.0 if np.isnan(X[:, j]).all() else float(np.nanmean(X[:, j])) for j in range(X.shape[1])])
    X = np.where(np.isnan(X), column_mean, X)                      # an unmeasurable feature counts as the average
    signs = np.array([1.0 if priors.get(n, 0.0) >= 0 else -1.0 for n in names])
    k = min(5, smallest)
    folds = _stratified_folds(y, k)

    per_c: dict[float, dict] = {}
    for C in C_GRID:
        model_loss, base_loss, model_auc, prior_auc = [], [], [], []
        for train_idx, test_idx in folds:
            m = fit(X[train_idx], y[train_idx], signs, C)
            m.names = list(names)
            p = 1.0 / (1.0 + np.exp(-np.clip(_logits(m, X[test_idx]), -30, 30)))
            model_loss.append(_log_loss(y[test_idx], p))
            base_loss.append(_log_loss(y[test_idx], np.full(len(test_idx), float(np.clip(y[train_idx].mean(), 1e-3, 1 - 1e-3)))))
            model_auc.append(auc(p, y[test_idx]))
            prior_auc.append(auc(_prior_score(X[test_idx], names, priors), y[test_idx]))
        per_c[C] = {"model_loss": model_loss, "base_loss": base_loss, "model_auc": model_auc, "prior_auc": prior_auc}
    best_C = min(C_GRID, key=lambda c: statistics.fmean(per_c[c]["model_loss"]))
    cell = per_c[best_C]

    gain = np.array(cell["base_loss"]) - np.array(cell["model_loss"])
    gain_sd = float(gain.std(ddof=1)) if len(gain) > 1 else 0.0
    t_gain = float(gain.mean() / (gain_sd / math.sqrt(len(gain)))) if gain_sd > 0 else (float("inf") if gain.mean() > 0 else 0.0)
    gate_gain = bool(gain.mean() > 0 and t_gain > _t_quantile(1 - GAIN_ALPHA, k - 1))

    diff = np.array(cell["model_auc"]) - np.array(cell["prior_auc"])
    diff_sd = float(diff.std(ddof=1)) if len(diff) > 1 else 0.0
    diff_se = diff_sd / math.sqrt(len(diff)) if len(diff) > 1 else 0.0
    gate_non_inferior = bool(diff.mean() >= -_t_quantile(1 - NON_INFERIORITY_ALPHA, k - 1) * diff_se)

    model = fit(X, y, signs, best_C)
    model.names = list(names)
    selected = gate_gain and gate_non_inferior
    report = {
        "trained": True, "outcomes": n, "accepted": positives, "declined": n - positives, "folds": k, "chosen_C": best_C,
        "cv_log_loss": {"model": round(statistics.fmean(cell["model_loss"]), 4), "no_information_baseline": round(statistics.fmean(cell["base_loss"]), 4),
                        "gain_t": None if math.isinf(t_gain) else round(t_gain, 2)},
        "cv_auc": {"model": round(statistics.fmean(cell["model_auc"]), 4), "design_priors": round(statistics.fmean(cell["prior_auc"]), 4),
                   "model_minus_priors": round(float(diff.mean()), 4), "standard_error": round(diff_se, 4)},
        "gates": {"beats_base_rate": gate_gain, "not_worse_than_priors": gate_non_inferior},
        "selected": selected,
        "decision": ("adopted: it predicts accept / decline better than the base rate and is not worse than the design priors on held-out folds"
                     if selected else
                     "not adopted: " + ("it does not beat the base rate on held-out folds" if not gate_gain else "it is significantly worse than the design priors on held-out folds")),
    }
    model.meta = {"source": "outcomes", "selected": selected, "n_outcomes": n, "trained_at": datetime.now(timezone.utc).isoformat(), "report": report}
    return model, report
