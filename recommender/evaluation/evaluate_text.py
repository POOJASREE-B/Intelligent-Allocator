"""How good is the text component on real, expert-judged data? (TalentCLEF 2026 Task A, English development set.)

Ten job postings are the queries, ~470 CVs are the corpus, and experts judged which CVs fit which posting. This script ranks the whole
corpus for each posting with several text-similarity variants and reports nDCG@10, MAP and Recall@50 per variant, with a bootstrap interval
over postings. It exists to (1) check that the text feature is better than chance on real data, (2) justify the TF-IDF configuration the
service uses against named alternatives, and (3) say plainly how little ten postings can settle.

    python evaluation/evaluate_text.py --zip ../../data/raw/talentclef_2026_taskA.zip

Only the text feature is evaluated: the skill and workload features need a skills catalogue and bookings that this dataset does not have.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sys
import zipfile
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from ranker import text as textsim  # noqa: E402

PREFIX = "TaskA/development/en/"
SEED = 20261111
BOOTSTRAP = 5000


def load(zip_path: Path):
    with zipfile.ZipFile(zip_path) as z:
        def read(name): return z.read(PREFIX + name).decode("utf-8", errors="replace")
        names = [n[len(PREFIX):] for n in z.namelist() if n.startswith(PREFIX) and not n.endswith("/")]
        queries = {n.split("/")[1]: read(n) for n in names if n.startswith("queries/")}
        corpus = {n.split("/")[1]: read(n) for n in names if n.startswith("corpus/")}
        qrels: dict[str, dict[str, int]] = {}
        for line in read("qrels.tsv").splitlines():
            parts = line.split("\t")
            if len(parts) >= 4:
                qrels.setdefault(parts[0], {})[parts[2]] = int(parts[3])
    return queries, corpus, qrels


def ndcg_at(ranked: list[str], rel: dict[str, int], k: int) -> float:
    gains = [rel.get(d, 0) for d in ranked[:k]]
    dcg = sum((2 ** g - 1) / math.log2(i + 2) for i, g in enumerate(gains))
    ideal = sorted(rel.values(), reverse=True)[:k]
    idcg = sum((2 ** g - 1) / math.log2(i + 2) for i, g in enumerate(ideal))
    return dcg / idcg if idcg > 0 else 0.0


def average_precision(ranked: list[str], rel: dict[str, int]) -> float:
    relevant = {d for d, g in rel.items() if g > 0}
    hits, total = 0, 0.0
    for i, d in enumerate(ranked):
        if d in relevant:
            hits += 1
            total += hits / (i + 1)
    return total / len(relevant) if relevant else 0.0


def recall_at(ranked: list[str], rel: dict[str, int], k: int) -> float:
    relevant = {d for d, g in rel.items() if g > 0}
    return len(relevant & set(ranked[:k])) / len(relevant) if relevant else 0.0


# ---------------------------------------------------------------------------------------------------------- the variants
def tfidf(ngram, sublinear=True):
    from sklearn.feature_extraction.text import TfidfVectorizer

    def score(query: str, docs: list[str]) -> np.ndarray:
        v = TfidfVectorizer(preprocessor=textsim.normalise, sublinear_tf=sublinear, stop_words="english", ngram_range=ngram, dtype=np.float64)
        m = v.fit_transform([query] + docs)
        return (m[1:] @ m[0].T).toarray().ravel()
    return score


def bm25(k1=1.5, b=0.75):
    token = re.compile(r"[a-z0-9]{2,}")
    from sklearn.feature_extraction.text import ENGLISH_STOP_WORDS as STOP

    def toks(t): return [w for w in token.findall(textsim.normalise(t)) if w not in STOP]

    def score(query: str, docs: list[str]) -> np.ndarray:
        d = [toks(x) for x in docs]
        n = len(d)
        avg = sum(len(x) for x in d) / max(1, n)
        df: dict[str, int] = {}
        for x in d:
            for w in set(x):
                df[w] = df.get(w, 0) + 1
        out = np.zeros(n)
        q = set(toks(query))
        for i, x in enumerate(d):
            tf: dict[str, int] = {}
            for w in x:
                tf[w] = tf.get(w, 0) + 1
            s = 0.0
            for w in q:
                if w in tf:
                    idf = math.log(1 + (n - df[w] + 0.5) / (df[w] + 0.5))
                    s += idf * tf[w] * (k1 + 1) / (tf[w] + k1 * (1 - b + b * len(x) / avg))
            out[i] = s
        return out
    return score


def random_order(seed=SEED):
    rng = np.random.default_rng(seed)
    return lambda query, docs: rng.random(len(docs))


VARIANTS = {
    "tfidf_unigram_sublinear": tfidf((1, 1)),
    "tfidf_uni_bigram_sublinear": tfidf((1, 2)),          # the one the service uses
    "tfidf_unigram_raw_tf": tfidf((1, 1), sublinear=False),
    "bm25": bm25(),
    "random_order": random_order(),
}
SERVICE_VARIANT = "tfidf_uni_bigram_sublinear"


def bootstrap(values: np.ndarray, rng) -> list[float]:
    means = [values[rng.integers(0, len(values), len(values))].mean() for _ in range(BOOTSTRAP)]
    return [round(float(np.percentile(means, 2.5)), 4), round(float(np.percentile(means, 97.5)), 4)]


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--zip", type=Path, default=Path(__file__).resolve().parents[2] / "data" / "raw" / "talentclef_2026_taskA.zip")
    ap.add_argument("--out", type=Path, default=Path(__file__).with_name("results.json"))
    args = ap.parse_args()
    queries, corpus, qrels = load(args.zip)
    qids = sorted(q for q in queries if q in qrels)
    doc_ids = sorted(corpus)
    docs = [corpus[d] for d in doc_ids]
    print(f"{len(qids)} postings, {len(doc_ids)} CVs, {sum(len(qrels[q]) for q in qids)} judgements")

    per: dict[str, dict[str, list[float]]] = {}
    for name, fn in VARIANTS.items():
        rows = {"ndcg10": [], "map": [], "recall50": []}
        for q in qids:
            scores = fn(queries[q], docs)
            order = [doc_ids[i] for i in np.argsort(-scores, kind="stable")]
            rows["ndcg10"].append(ndcg_at(order, qrels[q], 10))
            rows["map"].append(average_precision(order, qrels[q]))
            rows["recall50"].append(recall_at(order, qrels[q], 50))
        per[name] = rows

    rng = np.random.default_rng(SEED)
    methods = {}
    for name, rows in per.items():
        entry = {m: round(float(np.mean(v)), 4) for m, v in rows.items()}
        entry["ndcg10_interval95"] = bootstrap(np.array(rows["ndcg10"]), rng)
        entry["ndcg10_per_posting"] = [round(x, 4) for x in rows["ndcg10"]]
        if name != SERVICE_VARIANT:
            diff = np.array(per[SERVICE_VARIANT]["ndcg10"]) - np.array(rows["ndcg10"])
            entry["service_minus_this_ndcg10"] = {"mean": round(float(diff.mean()), 4), "interval95": bootstrap(diff, rng)}
        methods[name] = entry

    s = methods[SERVICE_VARIANT]
    r = methods["random_order"]
    summary = (f"On the TalentCLEF 2026 Task A English development set ({len(qids)} job postings, {len(doc_ids)} CVs, expert judgements) the text feature alone reaches "
               f"nDCG@10 {s['ndcg10']:.3f} (95% interval over postings {s['ndcg10_interval95'][0]:.3f} to {s['ndcg10_interval95'][1]:.3f}) against {r['ndcg10']:.3f} for a random order. "
               f"With only {len(qids)} postings the differences between TF-IDF variants and BM25 are within noise (see evaluation/results.json). "
               f"The judgements are binary and the CVs are synthetic, so this shows the text signal is real, not how well it would rank a real workforce.")
    result = {"dataset": "TalentCLEF 2026 Task A, English, development", "queries": len(qids), "documents": len(doc_ids), "judgements": sum(len(qrels[q]) for q in qids),
              "metric_note": "nDCG@10 with gain 2^rel - 1; the whole corpus is ranked for each posting. The skill and workload features are not evaluated here (no data for them).",
              "service_variant": SERVICE_VARIANT, "methods": methods, "summary": summary}
    args.out.write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(summary)
    for name, e in methods.items():
        print(f"{name:30s} nDCG@10 {e['ndcg10']:.3f} {e['ndcg10_interval95']}  MAP {e['map']:.3f}  R@50 {e['recall50']:.3f}")


if __name__ == "__main__":
    main()
