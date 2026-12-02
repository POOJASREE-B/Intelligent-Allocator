"""Text similarity between a project description and each person's profile and shared documents (TF-IDF, cosine)."""
from __future__ import annotations

import re

import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer

# Tokens that the default tokenizer would destroy: "C++" must not become "c", ".NET" must not become "net".
_SUBSTITUTIONS = [
    (re.compile(r"c\+\+"), "cpp"),
    (re.compile(r"(?<![a-z0-9])c#"), "csharp"),
    (re.compile(r"(?<![a-z0-9])f#"), "fsharp"),
    (re.compile(r"\.net(?![a-z0-9])"), "dotnet"),
    (re.compile(r"node\.js"), "nodejs"),
]


def normalise(text: str) -> str:
    text = (text or "").lower()
    for pattern, replacement in _SUBSTITUTIONS:
        text = pattern.sub(replacement, text)
    return text


def similarities(query: str, documents: list[str], ngram_range: tuple[int, int] = (1, 2)) -> np.ndarray:
    """Cosine similarity of the query to every document, in [0, 1].

    The vocabulary and the inverse document frequencies are fitted on the query and the documents of THIS request, so a word that every
    candidate shares (for example "experience") counts for little, and a word only one candidate has counts for a lot. Sublinear term
    frequency keeps a long CV from winning by repeating a word. An empty query or an empty pool gives zeros, never an error.
    """
    if not documents:
        return np.zeros(0)
    if not normalise(query).strip():
        return np.zeros(len(documents))
    vectoriser = TfidfVectorizer(preprocessor=normalise, sublinear_tf=True, stop_words="english", ngram_range=ngram_range, min_df=1, dtype=np.float64)
    try:
        matrix = vectoriser.fit_transform([query] + list(documents))
    except ValueError:                      # "empty vocabulary": nothing but stop words
        return np.zeros(len(documents))
    scores = (matrix[1:] @ matrix[0].T).toarray().ravel()      # rows are L2-normalised, so the dot product is the cosine
    return np.clip(scores, 0.0, 1.0)
