# Source datasets

The four archives the system reads are **not committed** (about 30 MB of third-party data with its own terms). Download them
and place them in this folder, with these exact names, before the first start:

| File | Where to get it |
|---|---|
| `esco_v1.2.1_classification_en_csv.zip` | ESCO downloads, <https://esco.ec.europa.eu/en/use-esco/download> (version 1.2.1, English, CSV) |
| `onet_30.3_db_csv.zip` | O*NET Resource Center, <https://www.onetcenter.org/database.html> (release 30.3, CSV) |
| `github-explore-topics.zip` | GitHub Explore, <https://github.com/github/explore> (the `topics/*/index.md` files, CC BY 4.0; used only for the computing scope) |
| `talentclef_2026_taskA.zip` | TalentCLEF 2026, Task A, <https://talentclef.github.io/talentclef/> (used only by `recommender/evaluation/evaluate_text.py`) |

Check the files against the SHA-256 values in `data/PROVENANCE.md` (PowerShell: `Get-FileHash -Algorithm SHA256 .\*.zip`).
Without ESCO and O*NET the API still starts, but the skills catalogue stays empty and skill search answers 503.
