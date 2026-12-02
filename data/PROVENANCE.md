# Data provenance

Only published datasets are used. Nothing in this project is hand-written reference data, and no model is trained on invented labels.
The archives live in `data/raw/` exactly as downloaded (they are git-ignored; see `data/raw/README.md`); the importer reads them in place.

| File | Source | Version | Licence | Used for |
|---|---|---|---|---|
| `esco_v1.2.1_classification_en_csv.zip` | European Commission, ESCO | v1.2.1 (English) | CC BY 4.0 | skill names and aliases, skill hierarchy, occupation-skill relations, curated skill-skill relations |
| `onet_30.3_db_csv.zip` | U.S. Department of Labor, O*NET Resource Center | 30.3 | CC BY 4.0 | technology skills, knowledge, skills, and which occupations use each |
| `talentclef_2026_taskA.zip` | TalentCLEF 2026 (CLEF), Task A | 2026 release | per the task's data-use terms | **evaluation only**: job postings, CVs and expert relevance judgements (`development/en`) |
| `github-explore-topics.zip` | GitHub, Inc., github.com/github/explore, commit `6ffcdaf4da016a7d0b442f39bbce3f50ddffbc8a` (16 Nov 2026); only the `topics/*/index.md` files and LICENSE.txt, unmodified | commit above | CC BY 4.0 | computing skills missing from ESCO and O*NET (JWT, REST API, Tailwind CSS ...) and their aliases; only topics with a Wikipedia article |

SHA-256 (the importer also stores each archive's hash in the table `catalog_meta`):

```
f9761b0b52be1828b38a3e5e0ae59a93a7b0ce358bc800f52f57a8b002adeb3e  esco_v1.2.1_classification_en_csv.zip
1a07f893d037ee81083cf6fdcf1c198bedd085beab4597d98702201448876fc4  onet_30.3_db_csv.zip
3437ef0437b0f603a15c5e3f8e62e3450ba24cb2bbbdbc5ad328829bbce0e179  talentclef_2026_taskA.zip
a2b6005ff9d692fcec1fa7b6fff2a3215b5b8b4f6665058c4e3f1b150d89ad6a  github-explore-topics.zip
```

## How the datasets are used

* ESCO and O*NET entries with the same normalised name are merged into one catalogue skill; both sources are recorded per skill.
* Relatedness between two skills is the cosine similarity of the sets of occupations that use them (computed per source, top 12 neighbours,
  cosine >= 0.30, minimum support 3 / 4 occupations), plus ESCO's own curated links at a constant 0.5. It is derived data, recomputed on import.
* Skill popularity is the number of occupations that use the skill; it only breaks ties when a search term is ambiguous.
* TalentCLEF is used to evaluate the text-similarity component (`docs/EVALUATION.md`). The TalentCLEF 2026 *test* split has no published
  judgements and is not scored.

## Demo data

`SEED_DEMO=N` creates N fictitious employees (`employeeNN@demo.invalid`). Their skills are clusters taken from the catalogue above;
the levels, years of experience and weekly hours are random draws (seeded, reproducible). They cannot sign in. They are labelled as demo data
in their profile and must not be mistaken for evidence about real people.

## The computing scope (what a person sees as "skills")

The catalogue still stores all of ESCO and O*NET, but only skills with `is_cs = 1` are offered in search, added from documents or found in
problem descriptions. A skill is in scope when it is:

1. in ESCO's digital skills collection **and** under ESCO's "working with computers" (S5) or ISCED-F 061 (ICT) groups, or
2. an O*NET technology in an information-technology category that O*NET flags as Hot Technology or In Demand, or that at least 10 occupations use, or
3. a GitHub Explore topic with a Wikipedia article, after removing games, entertainment, consumer apps, universities and other non-computing topics
   (`EXPLORE_EXCLUDE` in `CatalogImporter.java`; the only hand-written part of this rule, and it only removes).

A quality gate (`CatalogQuality.java`) then folds verb-phrase statements into the skill they name, drops sector, game and generic-class items and merges
spelling variants. Names that are also everyday words (Go, Swift, Spark, Design) need evidence in the text before they count; the word-frequency table
`backend/src/main/resources/catalog/common_words.tsv` comes from the `wordfreq` package 3.1.1 (code Apache-2.0, data CC BY-SA 4.0).

## Reference links (blueprint)
`backend/src/main/resources/blueprint/sources.tsv`: 64 curated links to publisher documentation, written by hand, not scraped. They were NOT opened when written (no internet in the build environment); the server re-checks them daily and hides only links answering 404/410.
