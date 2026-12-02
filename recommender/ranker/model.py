"""The 15 features, their weights, the score, and the explanation of every score."""
from __future__ import annotations

import json
import math
import os
from dataclasses import dataclass
from datetime import date
from pathlib import Path
from typing import Any

from . import text as textsim

MUST_WEIGHT = 1.0           # how much a "must have" counts when requirements are averaged
NICE_WEIGHT = 0.4           # ... and a "nice to have" (the same numbers the Java side uses for its own skill coverage)
RELATED_CAP = 0.5           # a related skill earns at most half the credit of the skill itself (already applied for the part computed in Java)
MISSING_BELOW = 0.05        # a requirement with no exact skill and less related credit than this counts as missing
DELAY_CAP_DAYS = 28         # waiting a month or more for someone is penalised the same as waiting exactly a month
YEARS_FOR_LEVEL = {1: 0.0, 2: 1.0, 3: 3.0, 4: 5.0, 5: 8.0}      # years of experience that usually go with a required level
MAX_REASONS = 8
MIN_REASON = 0.001

FEATURE_LABELS = {
    "must_exact": "Has the must-have skills (at the required level)",
    "must_related": "Related experience for must-have skills",
    "must_missing": "Must-have skills with no match at all",
    "nice_exact": "Has the nice-to-have skills",
    "nice_related": "Related experience for nice-to-have skills",
    "level_shortfall": "Below the required level on skills they have",
    "undocumented": "Skills claimed without a document that backs them",
    "text_norm": "Project text vs. profile and documents (relative to the best match)",
    "text_raw": "Project text vs. profile and documents (absolute)",
    "headline_match": "Project title and skills vs. their headline",
    "experience_fit": "Years of experience for the level required",
    "skill_depth": "Level reached on the required skills",
    "availability_fit": "Free hours per week vs. hours needed",
    "utilization": "Already busy (share of weekly capacity booked)",
    "start_delay": "Available later than the start date",
}
GROUPS = {
    "must_exact": "skills", "must_related": "skills", "must_missing": "skills", "nice_exact": "skills", "nice_related": "skills",
    "level_shortfall": "skills", "undocumented": "skills",
    "text_norm": "text", "text_raw": "text", "headline_match": "text",
    "experience_fit": "experience", "skill_depth": "experience",
    "availability_fit": "workload", "utilization": "workload", "start_delay": "workload",
}
SKILL_FEATURES = [name for name, group in GROUPS.items() if group == "skills"] + ["skill_depth"]
FEATURES = list(FEATURE_LABELS)
assert len(FEATURES) == 15


class RequestError(ValueError):
    """The request is malformed (answered with 422)."""


# ------------------------------------------------------------------------------------------------------------ weights
@dataclass(frozen=True)
class Weights:
    version: str
    positive: dict[str, float]
    penalties: dict[str, float]

    @property
    def all(self) -> dict[str, float]:
        return {**self.positive, **self.penalties}


def load_weights(path: str | os.PathLike | None = None) -> Weights:
    path = Path(path or os.environ.get("RANKER_WEIGHTS") or Path(__file__).with_name("weights.json"))
    raw = json.loads(path.read_text(encoding="utf-8"))
    positive, penalties = dict(raw["positive"]), dict(raw["penalties"])
    unknown = (set(positive) | set(penalties)) - set(FEATURES)
    missing = set(FEATURES) - (set(positive) | set(penalties))
    if unknown or missing:
        raise ValueError(f"weights file {path}: unknown features {sorted(unknown)}, missing features {sorted(missing)}")
    if set(positive) & set(penalties):
        raise ValueError("a feature cannot be both a reward and a penalty")
    if any(w < 0 for w in positive.values()) or any(w > 0 for w in penalties.values()):
        raise ValueError("rewards must be >= 0 and penalties <= 0")
    if not math.isclose(sum(positive.values()), 1.0, abs_tol=1e-9):
        raise ValueError(f"the reward weights must add up to 1, they add up to {sum(positive.values()):.6f}")
    return Weights(str(raw.get("version", "unversioned")), positive, penalties)


# ------------------------------------------------------------------------------------------------------------ request
def _number(value: Any, name: str, default: float | None = None, low: float | None = None, high: float | None = None) -> float | None:
    if value is None:
        return default
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        raise RequestError(f"{name} must be a number")
    if (low is not None and value < low) or (high is not None and value > high):
        raise RequestError(f"{name} is out of range")
    return float(value)


def _day(value: Any, name: str) -> date | None:
    if value in (None, ""):
        return None
    try:
        return date.fromisoformat(str(value)[:10])
    except ValueError:
        raise RequestError(f"{name} must be a date like 2026-01-31") from None


@dataclass(frozen=True)
class Requirement:
    importance: str          # MUST | NICE
    min_level: int


@dataclass(frozen=True)
class Signal:
    exact: float             # credit for having the skill itself: level / required level (capped at 1) x trust (1.0 documented, 0.85 declared)
    related: float           # relatedness x credit of the best related skill (before the cap)
    present: bool
    shortfall: float         # 0..1, how far below the required level
    documented: bool
    level: int


@dataclass(frozen=True)
class Candidate:
    id: int
    text: str
    headline: str
    years: float | None
    capacity: float
    committed: float
    available_from: date | None
    signals: tuple[Signal, ...]


@dataclass(frozen=True)
class Problem:
    title: str
    text: str
    hours: float
    start: date | None
    requirements: tuple[Requirement, ...]
    labels: tuple[str, ...]


MAX_CANDIDATES = 5000
MAX_REQUIREMENTS = 100


def parse_request(payload: Any) -> tuple[Problem, list[Candidate]]:
    if not isinstance(payload, dict) or not isinstance(payload.get("problem"), dict) or not isinstance(payload.get("candidates"), list):
        raise RequestError("expected {problem: {...}, candidates: [...]}")
    p = payload["problem"]
    reqs_raw = p.get("requirements") or []
    if not isinstance(reqs_raw, list) or len(reqs_raw) > MAX_REQUIREMENTS:
        raise RequestError(f"requirements must be a list of at most {MAX_REQUIREMENTS}")
    requirements, labels = [], []
    for i, r in enumerate(reqs_raw):
        if not isinstance(r, dict):
            raise RequestError(f"requirements[{i}] must be an object")
        importance = r.get("importance", "MUST")
        if importance not in ("MUST", "NICE"):
            raise RequestError(f"requirements[{i}].importance must be MUST or NICE")
        requirements.append(Requirement(importance, int(_number(r.get("min_level"), f"requirements[{i}].min_level", 3, 1, 5))))
        labels.append(str(r.get("label") or ""))
    problem = Problem(str(p.get("title") or ""), str(p.get("text") or ""), _number(p.get("hours_per_week"), "hours_per_week", 0, 0, 200),
                      _day(p.get("start_date"), "start_date"), tuple(requirements), tuple(labels))
    raw_candidates = payload["candidates"]
    if len(raw_candidates) > MAX_CANDIDATES:
        raise RequestError(f"at most {MAX_CANDIDATES} candidates per request")
    candidates, seen = [], set()
    for i, c in enumerate(raw_candidates):
        if not isinstance(c, dict) or isinstance(c.get("id"), bool) or not isinstance(c.get("id"), int):
            raise RequestError(f"candidates[{i}].id must be an integer")
        if c["id"] in seen:
            raise RequestError(f"candidates[{i}].id is repeated")
        seen.add(c["id"])
        sig_raw = c.get("signals") or []
        if len(sig_raw) != len(requirements):
            raise RequestError(f"candidates[{i}].signals must have one entry per requirement ({len(requirements)})")
        signals = []
        for j, s in enumerate(sig_raw):
            if not isinstance(s, dict):
                raise RequestError(f"candidates[{i}].signals[{j}] must be an object")
            signals.append(Signal(_number(s.get("exact"), "exact", 0.0, 0, 1), _number(s.get("related"), "related", 0.0, 0, 1), bool(s.get("present")),
                                  _number(s.get("shortfall"), "shortfall", 0.0, 0, 1), bool(s.get("documented")), int(_number(s.get("level"), "level", 0, 0, 5))))
        candidates.append(Candidate(c["id"], str(c.get("text") or ""), str(c.get("headline") or ""), _number(c.get("years_experience"), "years_experience", None, 0, 80),
                                    _number(c.get("weekly_capacity_hours"), "weekly_capacity_hours", 0, 0, 200), _number(c.get("committed_hours"), "committed_hours", 0, 0, 10_000),
                                    _day(c.get("available_from"), "available_from"), tuple(signals)))
    return problem, candidates


# ------------------------------------------------------------------------------------------------------------ features
def _mean(values: list[float]) -> float | None:
    return sum(values) / len(values) if values else None


def _weighted_mean(pairs: list[tuple[float, float]]) -> float:
    total = sum(w for _, w in pairs)
    return sum(v * w for v, w in pairs) / total if total else 0.0


def _importance_weight(r: Requirement) -> float:
    return MUST_WEIGHT if r.importance == "MUST" else NICE_WEIGHT


def features_for(problem: Problem, candidate: Candidate, text_raw: float, text_norm: float, headline: float) -> dict[str, float | None]:
    """All 15 measurements for one person, each in [0, 1]. A feature that cannot be measured for this project is None (and is left out)."""
    reqs = problem.requirements
    pairs = list(zip(reqs, candidate.signals))
    must = [(r, s) for r, s in pairs if r.importance == "MUST"]
    nice = [(r, s) for r, s in pairs if r.importance == "NICE"]
    related_credit = lambda s: 0.0 if s.present else RELATED_CAP * s.related            # noqa: E731
    present = [(r, s) for r, s in pairs if s.present]

    f: dict[str, float | None] = {
        "must_exact": _mean([s.exact for _, s in must]),
        "must_related": _mean([related_credit(s) for _, s in must]),
        "must_missing": _mean([1.0 if (not s.present and RELATED_CAP * s.related < MISSING_BELOW) else 0.0 for _, s in must]),
        "nice_exact": _mean([s.exact for _, s in nice]),
        "nice_related": _mean([related_credit(s) for _, s in nice]),
        "level_shortfall": _weighted_mean([(s.shortfall, _importance_weight(r)) for r, s in present]) if reqs else None,
        "undocumented": _weighted_mean([(0.0 if s.documented else 1.0, _importance_weight(r)) for r, s in present]) if reqs else None,
        "text_norm": text_norm,
        "text_raw": text_raw,
        "headline_match": headline,
        "skill_depth": _weighted_mean([(s.level / 5.0, _importance_weight(r)) for r, s in present]) if reqs else None,
    }
    # experience: how many years usually go with the highest level the project asks for (musts first)
    asked = [r.min_level for r, _ in must] or [r.min_level for r, _ in nice]
    needed_years = YEARS_FOR_LEVEL[max(asked)] if asked else 0.0
    if not reqs:
        f["experience_fit"] = None                                # nothing says what level the project needs
    elif needed_years <= 0:
        f["experience_fit"] = 1.0
    elif candidate.years is None:
        f["experience_fit"] = 0.5                                 # unknown is neither rewarded nor punished
    else:
        f["experience_fit"] = min(1.0, candidate.years / needed_years)
    # workload
    free = max(0.0, candidate.capacity - candidate.committed)
    f["availability_fit"] = 1.0 if problem.hours <= 0 else min(1.0, free / problem.hours)
    f["utilization"] = 1.0 if candidate.capacity <= 0 else min(1.0, candidate.committed / candidate.capacity)
    if candidate.available_from and problem.start and candidate.available_from > problem.start:
        f["start_delay"] = min(DELAY_CAP_DAYS, (candidate.available_from - problem.start).days) / DELAY_CAP_DAYS
    else:
        f["start_delay"] = 0.0
    return f


def active_weights(weights: Weights, measurable: set[str]) -> dict[str, float]:
    """Rewards of features that cannot be measured for this project are dropped and the rest are scaled to add up to 1 again;
    penalties keep their size (a missing must-have costs the same whatever else was measurable)."""
    rewards = {k: w for k, w in weights.positive.items() if k in measurable}
    total = sum(rewards.values())
    scaled = {k: w / total for k, w in rewards.items()} if total > 0 else {}
    return {**scaled, **{k: w for k, w in weights.penalties.items() if k in measurable}}


def rank(problem: Problem, candidates: list[Candidate], weights: Weights, learned: Any = None) -> dict[str, Any]:
    """`learned` (a ranker.learned.LearnedModel that passed its gates) replaces the fixed weights; otherwise the design priors score."""
    n = len(candidates)
    if n == 0:
        return {"model": model_summary(weights, active_weights(weights, set(FEATURES))), "results": []}
    docs = [c.text for c in candidates]
    raw = textsim.similarities(problem.title + "\n" + problem.text, docs)
    best = float(raw.max()) if n else 0.0
    headline_query = problem.title + " " + " ".join(problem.labels)
    headlines = textsim.similarities(headline_query, [c.headline for c in candidates], ngram_range=(1, 1))
    table = [features_for(problem, c, float(raw[i]), float(raw[i] / best) if best > 0 else 0.0, float(headlines[i])) for i, c in enumerate(candidates)]
    if learned is not None and learned.selected:
        return _rank_learned(candidates, table, learned)
    measurable = {k for k in FEATURES if all(row[k] is not None for row in table)}
    w = active_weights(weights, measurable)
    typical = {k: sum(row[k] for row in table) / n for k in w}
    results = []
    for i, c in enumerate(candidates):
        row = table[i]
        total = sum(w[k] * row[k] for k in w)
        reasons = [{"feature": k, "label": FEATURE_LABELS[k], "value": round(row[k], 4), "typical": round(typical[k], 4), "contribution": round(w[k] * (row[k] - typical[k]), 4)}
                   for k in w]
        reasons = sorted((r for r in reasons if abs(r["contribution"]) >= MIN_REASON), key=lambda r: (-abs(r["contribution"]), r["feature"]))[:MAX_REASONS]
        results.append({"id": c.id, "score": round(min(1.0, max(0.0, total)), 4), "text_score": round(row["text_norm"], 4),
                        "features": {k: round(v, 4) for k, v in row.items() if v is not None}, "reasons": reasons})
    return {"model": model_summary(weights, w), "results": results}


def _rank_learned(candidates: list[Candidate], table: list[dict], learned: Any) -> dict[str, Any]:
    results = []
    for c, row in zip(candidates, table):
        p = learned.predict(row)
        contrib = learned.contributions(row)
        mean = dict(zip(learned.names, learned.mean))
        reasons = [{"feature": k, "label": FEATURE_LABELS[k], "value": round(row[k], 4) if row[k] is not None else round(mean[k], 4),
                    "typical": round(mean[k], 4), "contribution": round(v, 4)} for k, v in contrib.items()]
        reasons = sorted((r for r in reasons if abs(r["contribution"]) >= MIN_REASON), key=lambda r: (-abs(r["contribution"]), r["feature"]))[:MAX_REASONS]
        results.append({"id": c.id, "score": round(p, 4), "text_score": round(row["text_norm"], 4),
                        "features": {k: round(v, 4) for k, v in row.items() if v is not None}, "reasons": reasons})
    return {"model": {"kind": "learned", "source": "allocation outcomes", "version": learned.meta.get("trained_at", "learned"),
                      "detail": ("Weights learned from real accept / decline decisions and adopted only after held-out validation. The score is the estimated "
                                 "chance that the person ACCEPTS, which is related to, but not the same as, being the best fit."),
                      "weights": learned.weights()}, "results": results}


def model_summary(weights: Weights, used: dict[str, float]) -> dict[str, Any]:
    return {
        "kind": "formula", "source": "design priors", "version": weights.version,
        "detail": ("A fixed weighted score over 15 measurements in four groups (skills, text, experience, workload). The weights are design priors set by design: "
                   "they are not learned from outcomes. Each score comes with the contribution of every measurement relative to the typical candidate in the same list."),
        "weights": {k: round(v, 4) for k, v in used.items()},
    }


def model_card(weights: Weights, evaluation: dict[str, Any] | None) -> dict[str, Any]:
    card = {
        "kind": "formula",
        "source": "design priors",
        "version": weights.version,
        "detail": model_summary(weights, weights.all)["detail"],
        "selection_rule": ("score = clip( sum of weight x measurement ), every measurement between 0 and 1. Rewards add up to 1; penalties subtract. "
                           "Measurements that cannot be taken for a project (for example skill coverage when no skills are listed) are left out and the rewards are scaled to add up to 1 again."),
        "features": {k: {"weight": weights.all[k], "group": GROUPS[k]} for k in FEATURES},
        "feature_labels": FEATURE_LABELS,
        "caveats": [
            "The weights are design priors chosen by design. They are not learned from hiring outcomes and have not been validated against them; "
            "they are published so that they can be challenged, and they live in one file (weights.json).",
            "Credit for a skill is level / required level (at most 1), times 1.0 for a skill backed by a document or 0.85 for a self-declared one; a related skill earns at most half. "
            "These conversions are fixed rules: no labelled data exists to learn them.",
            "Text similarity is TF-IDF cosine between the project text and each person's profile and shared documents. It rewards shared vocabulary, not understanding, "
            "and cannot tell 'built X' from 'never touched X'." + (" " + evaluation["summary"] if evaluation and evaluation.get("summary") else ""),
            "Experience uses the years the employee states. Availability looks at hours already booked in the period, not at future requests that have not been answered yet.",
            "A score orders the people in one list. It is not a probability of success, and a score from another list is not comparable.",
        ],
    }
    if evaluation:
        card["text_evaluation"] = evaluation
    return card
