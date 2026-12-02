# Evaluation

What was measured, how, and what it cannot tell you.

## The text component on expert judgements

`python evaluation/evaluate_text.py --zip ../data/raw/talentclef_2026_taskA.zip` (run from `recommender/`) ranks the whole TalentCLEF 2026 Task A English
development corpus (10 job postings as queries, 472 CVs, expert relevance judgements) with several text-similarity variants and writes
`recommender/evaluation/results.json` (shown on the model page of the app).

| Method | nDCG@10 | MAP | Recall@50 | 95% interval (over postings) |
|---|---|---|---|---|
| TF-IDF, unigram, sub-linear tf | 0.912 | 0.851 | 0.797 | 0.799 - 1.000 |
| **TF-IDF, unigram + bigram, sub-linear tf (used by the service)** | **0.909** | 0.857 | 0.810 | 0.795 - 1.000 |
| TF-IDF, unigram, raw tf | 0.909 | 0.853 | 0.799 | 0.775 - 1.000 |
| BM25 | 0.897 | 0.812 | 0.758 | 0.759 - 1.000 |
| Random order | 0.082 | 0.109 | 0.110 | 0.031 - 0.143 |

Per posting, the service variant scores 1.0 on six of ten postings, 0.82-0.84 on three, and **0.44 on one**: the average hides a posting the text
signal handles badly.

### How to read it

* nDCG@10 uses gain 2^rel - 1; the whole corpus is ranked for each posting.
* The differences between the TF-IDF variants and BM25 are within the noise of ten queries. The choice of the service variant rests on
  explainability and determinism (every score decomposes into words a person can read), not on a measured win.
* The judgements are binary and the CVs are synthetic, so this shows that the text signal is real, not how well it would rank a real workforce.

## The learned layer

`recommender/ranker/learned.py` fits a logistic regression on past accept/decline outcomes (features are the stored `explanation.features` snapshot of each proposal). Weights are sign-constrained (more
matching skills can never lower the score), L2-regularised, and the regularisation is chosen by cross-validation. A model is adopted only when (1) its held-out log-loss beats the base rate (one-sided 1% t-test) and
(2) its held-out AUC is not worse than the design priors (one-sided 5% non-inferiority). Otherwise the priors stay in use and the admin screen says why. It needs 20 outcomes, 5 of each kind. It is a
conservative gate, not a validation: selection bias and the feedback loop are described in the README. It is *not* trained on TalentCLEF; that corpus is used only for the text-component evaluation above.

## Which documents are accepted, and which skills are read from them

Only a resume / CV, a certificate or a research paper is accepted, and only when it really names skills (resume at least 3, paper at least 2, certificate at least 1). The kind is decided by transparent rules
(`DocumentClassifier`): section headings plus contact and date signals for a CV, the wording of certificates, and the structure of a paper (abstract, references, methodology ...). It is not a model: there is no verified
labelled collection of certificates or papers to train one on, and a refusal has to be explainable. Every refusal says what was found.

Measured here, on real text:
* **Recall on CVs:** all 472 English CVs of the TalentCLEF 2026 Task A development corpus are recognised as resumes. (They are one generator style, so this shows the rules do not reject ordinary CV layouts, not that every real-world CV passes.)
* **Refusals:** 400 of 400 ESCO occupation descriptions (job-posting-like text) are refused, as are an invoice, a news item, a recipe, a README and a project report with a technology stack. These are a small, partly hand-written negative set.
* **Skills read from a document** (`SkillIndex.extractFromDocument`): links and addresses are removed first ("linkedin.com" is not LinkedIn the skill); O*NET's broad descriptors (Monitoring, Writing, Science ...) and ESCO transversal
  skills are ignored; one word must be spelled like a catalogue name (so "reduced" is not REDUCE); a name never runs across a comma or line break; a several-word name must read like the name, not just share stems; a single
  ordinary word counts only when written like a name, repeated, or listed with other skills. Words that are ordinary in real CVs are *measured*: every stem found in at least 10% of the 472 English TalentCLEF CVs (447 stems)
  is never taken as a skill on its own. On a sample software resume the output is MySQL, Docker, Spring Boot, Flask, Java, JavaScript, Python, Git, JUnit, PyTorch, Postman, SQL, Jenkins ...; the false matches seen before
  (REDUCE, Forth, LinkedIn, Monitoring, "JavaScript Framework", securities) no longer appear. This was checked by reading outputs on a handful of documents, not against a labelled gold standard, so precision and
  recall of the skill reader are **not** measured.
* Some real ESCO alternative labels still produce odd matches ("state regulations" for constitutional law). They come from the catalogue.

## The weekly planner

The employer sets what each week must achieve (or takes the planner's proposal); the employee turns a goal into days (or takes the proposal). Goals of a week can never add up to more than the hours the employee agreed to.
What the planner **measures** from the system's own data: how long this person's tasks really take (hours spent against hours estimated at check-in; geometric mean, pulled towards everyone's figure while they have few finished
tasks and towards 1.0 while nobody has any; bounded to 0.5 to 3) and how much more a MUST requirement gets than a NICE one in the goals this employer wrote by hand (pulled towards 3 : 1 while there are few). What is a
**starting assumption**: the 3 : 1 value before any history, the "gap + 1" scaling of a requirement's score, the discount for hours already invested, and the study-before-practice split (gap / (gap + 2)). Each proposal prints
the numbers it used and says which are learned and from how many cases. None of this has been validated against project outcomes; that needs real usage.

## What is **not** evaluated

* **Skill coverage, experience and workload features.** No public dataset pairs staffing decisions with skills and bookings. The 15 weights are design
  priors (`recommender/ranker/weights.json`). They have not been fitted to or checked against outcomes.
* **The combined score.** Only the text part has ground truth.
* **OCR accuracy** on real scans.
* **Fairness.** The score uses skills, text, stated experience and hours; it was not audited for disparate impact on any group.

## Tests that guard behaviour (not accuracy)

`recommender/tests` check the feature maths, that a missing feature is dropped and the rewards rescaled, that explanation contributions are weight x
(value - typical), and the HTTP contract. `backend/src/test/.../integration` checks the capacity rule under concurrency, role separation and
token handling against a real MySQL.
