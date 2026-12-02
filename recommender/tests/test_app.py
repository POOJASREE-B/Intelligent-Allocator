import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import create_app  # noqa: E402
from ranker import model as m  # noqa: E402

BODY = {"problem": {"title": "API", "text": "python api", "hours_per_week": 10, "requirements": []},
        "candidates": [{"id": 7, "text": "python api engineer", "headline": "Engineer", "weekly_capacity_hours": 40, "committed_hours": 0, "signals": []}]}


def client(token=""):
    return create_app(m.load_weights(), token=token).test_client()


def test_health_and_rank_and_model_card():
    c = client()
    assert c.get("/health").get_json()["status"] == "ok"
    r = c.post("/v1/rank", json=BODY).get_json()
    assert r["results"][0]["id"] == 7 and r["model"]["kind"] == "formula"
    card = c.get("/v1/model").get_json()
    assert card["kind"] == "formula" and len(card["features"]) == 15 and card["caveats"]


def test_errors_use_the_detail_shape():
    c = client()
    bad = c.post("/v1/rank", json={"nope": 1})
    assert bad.status_code == 422 and "detail" in bad.get_json()
    assert c.post("/v1/rank", data="not json", content_type="application/json").status_code == 422
    assert c.get("/missing").status_code == 404 and c.get("/v1/rank").status_code == 405


def test_internal_token_is_enforced_when_configured():
    c = client("s3cret")
    assert c.post("/v1/rank", json=BODY).status_code == 401
    assert c.post("/v1/rank", json=BODY, headers={"X-Internal-Token": "wrong"}).status_code == 401
    assert c.post("/v1/rank", json=BODY, headers={"X-Internal-Token": "s3cret"}).status_code == 200
    assert c.get("/health").status_code == 200                      # the container health check carries no secret
