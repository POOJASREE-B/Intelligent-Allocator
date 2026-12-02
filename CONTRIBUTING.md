# Contributing

Thanks for helping. The short version: small pull requests, with a test, that keep `main` green.

## Set up

You need Docker Desktop, JDK 17 + Maven 3.9 (for the backend), Python 3.12 (recommender) and Node 20 (frontend).
Put the three data archives in `data/raw` (see `data/raw/README.md`).

```powershell
docker compose up -d mysql recommender                  # database and recommender on localhost:3317 and :5055
cd backend;     mvn spring-boot:run                      # API on :8080 (docs at /docs)
cd frontend;    npm ci; npm run dev                      # web on :5173, proxied to the API
```

## Before you push

| Part | Command |
|---|---|
| Backend (unit + integration; the integration tests start MySQL through Docker and are skipped without it) | `cd backend; mvn -B verify` |
| Recommender | `cd recommender; pip install -r requirements-dev.txt; python -m pytest` |
| Frontend | `cd frontend; npm run lint; npm test; npm run build` |

CI runs the same commands plus dependency and image scans (`.github/workflows/ci.yml`).

## Rules that protect users

* **The allocation rule is the product.** Anything touching `AllocationService`, `EmployeeDataService.committedHours` or the lock order
  (employee, then problem, then allocation) needs a test in `AllocationCapacityIT` that fails without the change.
* **The database schema belongs to Flyway.** Never edit an applied migration; add `V<n>__description.sql`.
* **No personal data in logs, audit rows or error messages.** No passwords, tokens or request bodies.
* **New endpoints** need a role check (`@PreAuthorize`), an ownership check for every id they accept, and an entry in `AccessControlIT` if they
  introduce a new kind of access.
* **Ranking changes** that move weights or features must say what evidence supports them (see `docs/DECISIONS.md`).
* Keep the React app's API contract: JSON in `snake_case`, errors as `{"detail": ...}`.

## Commits and pull requests

Imperative subject line under 72 characters ("Reject allocations above 100% capacity"), a body that explains why. One topic per pull
request; link the issue. Describe how you tested it, and what you could not test.
