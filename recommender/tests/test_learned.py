import sys
from pathlib import Path

import numpy as np
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import create_app  # noqa: E402
from ranker import learned as L  # noqa: E402
from ranker import model as m  # noqa: E402

W = m.load_weights()
NAMES = m.FEATURES


def make_rows(n, seed, signal=True):
    """Synthetic outcomes: people accept when they are free and the work fits; busy people decline. Noise keeps it honest."""
    rng = np.random.default_rng(seed)
    rows = []
    for _ in range(n):
        f = {k: float(rng.random()) for k in NAMES}
        z = (3.0 * f["availability_fit"] - 3.0 * f["utilization"] + 2.0 * f["must_exact"] - 1.0) if signal else 0.0
        label = int(rng.random() < 1 / (1 + np.exp(-z)))
        rows.append({"features": f, "label": label})
    return rows


def test_a_real_signal_is_learned_and_adopted():
    model, report = L.train(make_rows(300, 1), NAMES, W.all)
    assert report["selected"] and model.selected, report
    w = model.weights()
    assert w["availability_fit"] > 0 and w["utilization"] <= 0 and w["must_exact"] > 0
    assert report["cv_log_loss"]["model"] < report["cv_log_loss"]["no_information_baseline"]


def test_signs_are_constrained_whatever_the_data_say():
    rows = make_rows(300, 2)
    for r in rows:                      # make "missing a must-have" look GOOD in the data: the model must still not reward it
        r["label"] = int(r["features"]["must_missing"] > 0.5)
    model, _ = L.train(rows, NAMES, W.all)
    assert model.weights()["must_missing"] <= 0
    assert all(model.weights()[k] >= 0 for k in W.positive)
    assert all(model.weights()[k] <= 0 for k in W.penalties)


def test_pure_noise_is_not_adopted():
    model, report = L.train(make_rows(200, 3, signal=False), NAMES, W.all)
    assert not report["selected"]
    assert model is not None and not model.selected          # the decision and its evidence are still reported


def test_too_few_outcomes_means_no_model_at_all():
    model, report = L.train(make_rows(15, 4), NAMES, W.all)
    assert model is None and report["trained"] is False and "needs at least" in report["reason"]
    rows = make_rows(40, 5)
    for r in rows:
        r["label"] = 1
    model, report = L.train(rows, NAMES, W.all)
    assert model is None and not report["trained"]


def test_missing_measurements_are_tolerated():
    rows = make_rows(120, 6)
    for r in rows[::2]:
        r["features"]["must_exact"] = None
    model, report = L.train(rows, NAMES, W.all)
    assert report["trained"] and np.isfinite(model.coef).all()


@pytest.mark.parametrize("bad", [
    [{"features": {}, "label": 2}], [{"features": {"must_exact": "x"}, "label": 1}], [{"features": {"must_exact": float("inf")}, "label": 1}],
    [{"features": [], "label": 1}], ["nope"], [{"features": {"must_exact": True}, "label": True}],
])
def test_malformed_training_rows_are_refused(bad):
    with pytest.raises(L.TrainingError):
        L.train(bad, NAMES, W.all)


def test_a_malformed_model_is_refused():
    good, _ = L.train(make_rows(200, 7), NAMES, W.all)
    payload = good.to_json()
    assert L.LearnedModel.from_json(payload, NAMES).selected == good.selected
    for key, value in (("coef", [1.0]), ("scale", [0.0] * 15), ("mean", [float("nan")] * 15), ("intercept", "x"), ("names", ["a"])):
        broken = {**payload, key: value}
        with pytest.raises(L.TrainingError):
            L.LearnedModel.from_json(broken, NAMES)
    with pytest.raises(L.TrainingError):
        L.LearnedModel.from_json("string", NAMES)


def test_auc_matches_the_textbook_definition():
    y = np.array([1, 1, 0, 0])
    assert L.auc(np.array([0.9, 0.8, 0.2, 0.1]), y) == 1.0
    assert L.auc(np.array([0.1, 0.2, 0.8, 0.9]), y) == 0.0
    assert L.auc(np.array([0.5, 0.5, 0.5, 0.5]), y) == 0.5


def _person(i, committed, capacity=40):
    return dict(id=i, text="python developer", headline="Developer", years_experience=5, weekly_capacity_hours=capacity, committed_hours=committed, signals=[])


BODY = {"problem": {"title": "API", "text": "python api", "hours_per_week": 10, "requirements": []}, "candidates": [_person(1, 38), _person(2, 0)]}


def test_rank_uses_the_learned_model_when_one_is_supplied_and_adopted():
    model, report = L.train(make_rows(300, 8), NAMES, W.all)
    assert report["selected"]
    c = create_app(W, token="").test_client()
    answer = c.post("/v1/rank", json={**BODY, "model": model.to_json()}).get_json()
    assert answer["model"]["kind"] == "learned"
    scores = {r["id"]: r["score"] for r in answer["results"]}
    assert scores[2] > scores[1]                        # the free person is likelier to accept than the one at 95% load
    assert all(0 <= s <= 1 for s in scores.values())
    assert answer["results"][0]["reasons"]


def test_a_model_that_was_not_adopted_is_never_used_for_ranking():
    model, _ = L.train(make_rows(200, 9, signal=False), NAMES, W.all)
    assert not model.selected
    answer = create_app(W, token="").test_client().post("/v1/rank", json={**BODY, "model": model.to_json()}).get_json()
    assert answer["model"]["kind"] == "formula"


def test_a_broken_model_falls_back_to_the_priors_instead_of_failing():
    answer = create_app(W, token="").test_client().post("/v1/rank", json={**BODY, "model": {"names": ["x"]}})
    assert answer.status_code == 200 and answer.get_json()["model"]["kind"] == "formula"


def test_train_endpoint_round_trip_and_validation():
    c = create_app(W, token="").test_client()
    ok = c.post("/v1/train", json={"rows": make_rows(200, 10)}).get_json()
    assert ok["report"]["trained"] and ok["model"]["meta"]["source"] == "outcomes"
    few = c.post("/v1/train", json={"rows": make_rows(5, 11)}).get_json()
    assert few["model"] is None and few["report"]["trained"] is False
    assert c.post("/v1/train", json={"rows": "x"}).status_code == 422
    assert c.post("/v1/train", json={"rows": [{"features": {}, "label": 5}]}).status_code == 422
    assert create_app(W, token="s").test_client().post("/v1/train", json={"rows": []}).status_code == 401
