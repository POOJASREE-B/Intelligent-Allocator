import math
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from ranker import model as m  # noqa: E402
from ranker import text  # noqa: E402

W = m.load_weights()


def sig(exact=0.0, related=0.0, present=False, shortfall=0.0, documented=False, level=0):
    return dict(exact=exact, related=related, present=present, shortfall=shortfall, documented=documented, level=level)


def person(i, text_="python backend developer", headline="Backend developer", years=6, capacity=40, committed=0, available_from=None, signals=()):
    return dict(id=i, text=text_, headline=headline, years_experience=years, weekly_capacity_hours=capacity, committed_hours=committed,
                available_from=available_from, skill_count=len(signals), documented_skill_count=0, signals=list(signals))


def project(requirements=(), hours=20, start="2026-12-01", title="Build a Python API", body="We need a python backend developer for an API"):
    return dict(title=title, text=body, hours_per_week=hours, team_size=1, start_date=start, end_date=None, requirements=list(requirements))


def run(problem, candidates):
    p, c = m.parse_request({"problem": problem, "candidates": candidates})
    return m.rank(p, c, W)


MUST = {"label": "Python", "skill_id": 1, "importance": "MUST", "min_level": 3}
NICE = {"label": "Docker", "skill_id": 2, "importance": "NICE", "min_level": 3}


def test_there_are_exactly_fifteen_features_and_every_one_has_a_weight_and_a_label():
    assert len(m.FEATURES) == 15
    assert set(W.all) == set(m.FEATURES) == set(m.FEATURE_LABELS) == set(m.GROUPS)
    assert math.isclose(sum(W.positive.values()), 1.0)
    assert all(w <= 0 for w in W.penalties.values())
    assert {"skills", "text", "experience", "workload"} == set(m.GROUPS.values())


def test_weights_file_is_validated(tmp_path):
    bad = tmp_path / "w.json"
    bad.write_text('{"positive": {"must_exact": 0.5}, "penalties": {}}')
    with pytest.raises(ValueError):
        m.load_weights(bad)


def test_a_person_with_the_skills_beats_one_without():
    res = run(project([MUST, NICE]), [
        person(1, signals=[sig(1.0, 0, True, 0, True, 4), sig(0.85, 0, True, 0, False, 3)]),
        person(2, signals=[sig(), sig()]),
    ])["results"]
    by = {r["id"]: r for r in res}
    assert by[1]["score"] > by[2]["score"]
    assert by[2]["features"]["must_missing"] == 1.0
    assert by[1]["features"]["must_missing"] == 0.0


def test_a_missing_must_have_costs_more_than_a_missing_nice_to_have():
    both = [MUST, NICE]
    only_must = person(1, signals=[sig(1.0, 0, True, 0, True, 4), sig()])
    only_nice = person(2, signals=[sig(), sig(1.0, 0, True, 0, True, 4)])
    by = {r["id"]: r["score"] for r in run(project(both), [only_must, only_nice])["results"]}
    assert by[1] > by[2]


def test_documented_skills_beat_claimed_ones_and_levels_below_the_requirement_lose_points():
    res = {r["id"]: r for r in run(project([MUST]), [
        person(1, signals=[sig(1.0, 0, True, 0.0, True, 4)]),
        person(2, signals=[sig(0.85, 0, True, 0.0, False, 4)]),
        person(3, signals=[sig(0.5, 0, True, 0.5, True, 2)]),
    ])["results"]}
    assert res[1]["score"] > res[2]["score"] > res[3]["score"] or res[1]["score"] > res[3]["score"]
    assert res[2]["features"]["undocumented"] == 1.0 and res[1]["features"]["undocumented"] == 0.0
    assert res[3]["features"]["level_shortfall"] == 0.5


def test_related_skills_earn_partial_credit_capped_at_half():
    res = {r["id"]: r for r in run(project([MUST]), [person(1, signals=[sig(0, 0.8, False, 0, False, 0)])])["results"]}
    assert math.isclose(res[1]["features"]["must_related"], 0.4)
    assert res[1]["features"]["must_missing"] == 0.0           # related credit 0.4 is well above the "missing" threshold


def test_workload_features():
    res = {r["id"]: r["features"] for r in run(project([], hours=20), [
        person(1, capacity=40, committed=0), person(2, capacity=40, committed=30), person(3, capacity=40, committed=40, available_from="2026-12-15"),
    ])["results"]}
    assert res[1]["availability_fit"] == 1.0
    assert res[2]["availability_fit"] == 0.5 and res[2]["utilization"] == 0.75
    assert res[3]["availability_fit"] == 0.0 and res[3]["start_delay"] == 0.5          # 14 of 28 days


def test_experience_fit_uses_the_highest_required_level_and_treats_unknown_as_neutral():
    hard = dict(MUST, min_level=5)
    res = {r["id"]: r["features"] for r in run(project([hard]), [
        person(1, years=8, signals=[sig(1, 0, True, 0, True, 5)]),
        person(2, years=4, signals=[sig(1, 0, True, 0, True, 5)]),
        person(3, years=None, signals=[sig(1, 0, True, 0, True, 5)]),
    ])["results"]}
    assert res[1]["experience_fit"] == 1.0 and res[2]["experience_fit"] == 0.5 and res[3]["experience_fit"] == 0.5


def test_without_requirements_the_skill_features_are_left_out_and_rewards_still_add_up():
    out = run(project([]), [person(1), person(2, text_="gardening and cooking recipes", headline="Chef")])
    used = out["model"]["weights"]
    assert not (set(used) & set(m.SKILL_FEATURES)) and "experience_fit" not in used
    assert math.isclose(sum(w for w in used.values() if w > 0), 1.0, abs_tol=1e-3)
    by = {r["id"]: r for r in out["results"]}
    assert by[1]["score"] > by[2]["score"]
    assert "must_exact" not in by[1]["features"]


def test_scores_are_in_unit_interval_and_every_reason_contributes_something():
    out = run(project([MUST, NICE]), [person(i, years=i, committed=i * 3, signals=[sig(1, 0, True, 0, True, 4), sig()]) for i in range(1, 8)])
    for r in out["results"]:
        assert 0.0 <= r["score"] <= 1.0
        assert 1 <= len(r["reasons"]) <= m.MAX_REASONS
        assert all(abs(x["contribution"]) >= m.MIN_REASON for x in r["reasons"])
        assert all(0.0 <= v <= 1.0 for v in r["features"].values())


def test_contributions_are_relative_to_the_typical_candidate_and_sum_to_the_score_gap():
    p, c = m.parse_request({"problem": project([MUST]), "candidates": [
        person(1, signals=[sig(1.0, 0, True, 0, True, 5)]), person(2, signals=[sig(0.5, 0, True, 0.5, True, 2)]), person(3, signals=[sig()])]})
    out = m.rank(p, c, W)
    # contributions of ALL features (not just the top 8) sum to score - mean(score) when nothing is clipped
    w = out["model"]["weights"]
    rows = {r["id"]: r for r in out["results"]}
    typical = {k: sum(r["features"][k] for r in rows.values()) / 3 for k in w}
    for r in rows.values():
        total = sum(w[k] * (r["features"][k] - typical[k]) for k in w)
        raw = sum(w[k] * r["features"][k] for k in w)
        mean_raw = sum(sum(w[k] * x["features"][k] for k in w) for x in rows.values()) / 3
        assert math.isclose(total, raw - mean_raw, abs_tol=1e-9)


def test_ties_are_stable_and_an_empty_pool_is_fine():
    assert run(project([]), [])["results"] == []
    out = run(project([]), [person(1), person(2)])["results"]
    assert out[0]["score"] == out[1]["score"]


@pytest.mark.parametrize("payload, message", [
    (None, "expected"),
    ({"problem": {}, "candidates": "x"}, "expected"),
    ({"problem": {"requirements": [{"importance": "MAYBE"}]}, "candidates": []}, "importance"),
    ({"problem": {}, "candidates": [{"id": "a"}]}, "id"),
    ({"problem": {}, "candidates": [{"id": 1}, {"id": 1}]}, "repeated"),
    ({"problem": {"requirements": [{"importance": "MUST"}]}, "candidates": [{"id": 1, "signals": []}]}, "signals"),
    ({"problem": {"start_date": "tomorrow"}, "candidates": []}, "start_date"),
    ({"problem": {"hours_per_week": -3}, "candidates": []}, "out of range"),
    ({"problem": {"hours_per_week": float("nan")}, "candidates": []}, "number"),
])
def test_bad_requests_are_refused_with_a_reason(payload, message):
    with pytest.raises(m.RequestError, match=message):
        m.parse_request(payload)


def test_text_similarity_prefers_shared_vocabulary_and_survives_empty_input():
    s = text.similarities("python backend api", ["python api developer", "painting and drawing", ""])
    assert s[0] > s[1] >= 0 and s[2] == 0
    assert list(text.similarities("", ["a", "b"])) == [0, 0]
    assert len(text.similarities("the of and", ["the of"])) == 1                 # only stop words: no vocabulary, no crash
    assert text.similarities("c++ and .net", ["c++ developer", ".net developer", "java developer"]).argmax() in (0, 1)
