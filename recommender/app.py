"""The recommender service: ranks employees for a project and explains every score.

    POST /v1/rank    {problem, candidates}  ->  {model, results[{id, score, text_score, features, reasons}]}
    GET  /v1/model   the model card (what the score is, its weights, what it cannot tell you)
    GET  /health     liveness

The Spring Boot API owns all data and all access rules; this service receives what it needs for one ranking, keeps nothing, and
returns numbers. If RANKER_TOKEN is set, callers must send the same value in X-Internal-Token.
"""
from __future__ import annotations

import hmac
import json
import logging
import os
from pathlib import Path

from flask import Flask, jsonify, request

from ranker import learned as learning
from ranker import model as ranking

log = logging.getLogger("recommender")


def _load_evaluation() -> dict | None:
    path = Path(os.environ.get("RANKER_EVALUATION", Path(__file__).parent / "evaluation" / "results.json"))
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def create_app(weights: ranking.Weights | None = None, token: str | None = None) -> Flask:
    app = Flask(__name__)
    app.config["MAX_CONTENT_LENGTH"] = int(os.environ.get("RANKER_MAX_BODY_MB", "20")) * 1024 * 1024
    app.json.sort_keys = False
    weights = weights or ranking.load_weights()
    secret = token if token is not None else os.environ.get("RANKER_TOKEN", "")
    evaluation = _load_evaluation()

    def error(status: int, detail: str):
        return jsonify({"detail": detail}), status

    @app.before_request
    def authenticate():
        if secret and request.path != "/health":
            if not hmac.compare_digest(request.headers.get("X-Internal-Token", ""), secret):
                return error(401, "Not authenticated")
        return None

    @app.get("/health")
    def health():
        return jsonify({"status": "ok", "model": weights.version})

    @app.get("/v1/model")
    def model_card():
        return jsonify(ranking.model_card(weights, evaluation))

    @app.post("/v1/rank")
    def rank():
        payload = request.get_json(silent=True)
        try:
            problem, candidates = ranking.parse_request(payload)
        except ranking.RequestError as exc:
            return error(422, str(exc))
        learned = None
        supplied = payload.get("model") if isinstance(payload, dict) else None
        if supplied is not None:
            try:
                learned = learning.LearnedModel.from_json(supplied, ranking.FEATURES)
            except learning.TrainingError as exc:
                log.warning("ignoring the supplied learned model: %s", exc)       # a bad model must never stop rankings: the priors take over
        return jsonify(ranking.rank(problem, candidates, weights, learned))

    @app.post("/v1/train")
    def train():
        """Fit the learned layer from accept / decline outcomes: {rows: [{features: {...}, label: 0|1}]} -> {model, report}.
        Stateless: the caller (Spring Boot) stores the result and sends it back with each ranking request."""
        payload = request.get_json(silent=True)
        if not isinstance(payload, dict) or not isinstance(payload.get("rows"), list):
            return error(422, "expected {rows: [...]}")
        try:
            model, report = learning.train(payload["rows"], ranking.FEATURES, weights.all)
        except learning.TrainingError as exc:
            return error(422, str(exc))
        return jsonify({"model": model.to_json() if model else None, "report": report})

    @app.errorhandler(413)
    def too_large(_e):
        return error(413, "The request is too large.")

    @app.errorhandler(404)
    def not_found(_e):
        return error(404, "Not found")

    @app.errorhandler(405)
    def not_allowed(_e):
        return error(405, "Method not allowed")

    @app.errorhandler(Exception)
    def unexpected(e):
        log.exception("unhandled error")
        return error(500, "The recommender had a problem.")

    return app
