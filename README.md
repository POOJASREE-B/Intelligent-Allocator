# Intelligent Allocator

A workforce allocation and analytics platform. An employer describes a project and the skills it needs. The system ranks the employees who fit, explains every score, and lets the employer send a request. The employee accepts or declines, follows a project plan, and logs hours. An assignment that would push someone above 100% of their weekly capacity is refused, so nobody is double-booked.

![License](https://img.shields.io/badge/license-MIT-blue.svg)
![Java](https://img.shields.io/badge/Java-17-orange.svg)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-6db33f.svg)
![MySQL](https://img.shields.io/badge/MySQL-8.4-4479a1.svg)

## Contents

1. [What problem it solves](#what-problem-it-solves)
2. [Features](#features)
3. [Tech stack](#tech-stack)
4. [Architecture](#architecture)
5. [Quick start](#quick-start)
6. [Configuration](#configuration)
7. [Running the tests](#running-the-tests)
8. [How the main rules work](#how-the-main-rules-work)
9. [Project layout](#project-layout)
10. [Documentation](#documentation)
11. [Known limitations](#known-limitations)
12. [License and data sources](#license-and-data-sources)

## What problem it solves

Assigning people to projects is usually done by memory and spreadsheets. That leads to three recurring problems: the best-fit person is overlooked, the same person is promised to several projects at once, and nobody can say afterwards why a person was chosen.

This project addresses each of them:

- **Matching.** Candidates are ranked by skill coverage, text similarity to the project description, experience, and workload.
- **Explainability.** Every score comes with the contribution of each of its 15 features, so a decision can be justified.
- **Capacity.** The database enforces a weekly-hours limit under concurrent requests, so double-booking cannot happen.
- **Planning.** When an employee accepts, a step-by-step plan is generated for that specific project, with priorities, order, and recommended weekly hours.

## Features

| Role | What they can do |
|---|---|
| Employee | Keep a profile with skills and levels. Upload a resume, certificate, or research paper (PDF, Word, text, or scanned image) and have skills read from it. Set weekly availability. Accept or decline requests. Follow a plan, mark tasks done, log hours (including extra work), and export a timesheet. |
| Employer | Post a project with required skills and see a generated plan preview with recommended hours. See a ranked list of candidates with reasons. Send requests. Edit or approve plans. Close projects as completed or cancelled. View workforce analytics. |
| Administrator | Manage accounts and read the audit trail. Administrators cannot open resumes or documents. |

Also included: two-factor sign-in (TOTP), password reset by e-mail, "sign out everywhere", download or erase all of my data, in-app notifications and reminders, an audit trail, rate limiting, and encryption of uploaded files, extracted text, and bios at rest.

## Tech stack

| Layer | Technology |
|---|---|
| API | Java 17, Spring Boot 3.3, Spring Security (JWT with rotating refresh tokens), JdbcTemplate and Hibernate, Flyway migrations |
| Database | MySQL 8.4 |
| Recommender | Python 3.12, Flask, scikit-learn (TF-IDF) |
| Web | React 18, Vite, Tailwind CSS, served by nginx |
| Packaging | Docker and Docker Compose |
| Tests | JUnit 5, Testcontainers (real MySQL), pytest, Vitest |

## Architecture

```mermaid
flowchart LR
  B[Browser] --> N[nginx + React, port 3000]
  N -->|/api| A[Spring Boot API, port 8080]
  A -->|JDBC| M[(MySQL 8.4)]
  A -->|HTTP /v1/rank| F[Flask recommender, port 5000]
  A -.->|process with timeouts| T[Tesseract OCR]
  A -.->|read once at start| D[(ESCO and O*NET archives)]
```

The Spring Boot API owns everything that must be correct: authentication, roles, the database, and the capacity check. The Flask service is a stateless scoring function. It receives a project and a list of candidates and returns a ranked list with reasons. It never touches the database. If it is unavailable, the API falls back to a simpler built-in ranker, and each response states which model produced the order.

More detail is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Quick start

### Prerequisites

- [Docker Desktop](https://www.docker.com/products/docker-desktop/) (includes Docker Compose), running
- [Git](https://git-scm.com/)
- About 4 GB of free memory for the containers

You do not need Java, Maven, Python, or Node installed to run the application. They are only needed to run the tests outside Docker.

### 1. Get the code

```
git clone https://github.com/<your-username>/intelligent-allocator.git
cd intelligent-allocator
```

### 2. Add the skill catalogue data

The skills catalogue is built from published datasets that are not stored in this repository because they have their own licences. Download them and place the four files in `data/raw/` with exactly these names. The links and file checksums are in [data/raw/README.md](data/raw/README.md).

| File | Source |
|---|---|
| `esco_v1.2.1_classification_en_csv.zip` | ESCO |
| `onet_30.3_db_csv.zip` | O*NET |
| `github-explore-topics.zip` | GitHub Explore |
| `talentclef_2026_taskA.zip` | TalentCLEF 2026 (only used by the evaluation script) |

Without ESCO and O*NET the API still starts, but the skills catalogue stays empty and skill search returns 503.

### 3. Start everything

Windows (cmd):

```
set ADMIN_EMAIL=you@example.com&& set ADMIN_PASSWORD=Choose-a-Strong-1!&& set SEED_DEMO=12&& docker compose up --build -d
```

macOS or Linux:

```
ADMIN_EMAIL=you@example.com ADMIN_PASSWORD='Choose-a-Strong-1!' SEED_DEMO=12 docker compose up --build -d
```

The first start imports the skill catalogue and takes a few minutes. Until it finishes, `/api/health` answers 503. Follow progress with:

```
docker compose logs -f api
```

`ADMIN_EMAIL` and `ADMIN_PASSWORD` create the first administrator. `SEED_DEMO=12` adds 12 demo employees built from real catalogue skill clusters so the ranking has people to rank. Demo accounts cannot be signed in to. Register real employee and employer accounts in the web app to try the full flow.

### 4. Open it

| What | Address |
|---|---|
| Web application | http://localhost:3000 |
| API documentation (Swagger UI) | http://localhost:8088/docs |
| Recommender | http://localhost:5055 |
| MySQL | localhost:3317 |

### 5. Try the main flow

1. Register one account as an **Employer** and one as an **Employee** (use two browser profiles or a private window).
2. As the employee, open the profile, add skills, and set weekly availability.
3. As the employer, choose **Post a problem**. Describe the project and list the required skills. A plan preview with recommended weekly hours appears as you type.
4. Open the project and view the ranked candidates and the explanation behind each score.
5. Send a request. As the employee, accept it. A plan is created automatically for the project.
6. Work through the plan, log hours, and finish the project. Try sending a request that would exceed the employee's weekly capacity to see it refused.

### Stopping and resetting

```
docker compose down
```

To also delete the database and uploaded files:

```
docker compose down -v
```

## Configuration

Copy `.env.example` to `.env` to change ports or secrets. Every value is optional on a laptop. On a server, set all of them. `ENVIRONMENT=production` makes the API refuse to start with unsafe settings (short JWT secret, no encryption key, development database password, localhost URLs).

| Variable | Purpose |
|---|---|
| `JWT_SECRET` | Signs access tokens. At least 32 random characters. |
| `DATA_ENCRYPTION_KEY` | Encrypts uploads and bios. Losing it makes them unreadable, so back it up. |
| `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD` | Database credentials. |
| `RANKER_TOKEN` | Shared secret between the API and the recommender. |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Create the first administrator at start-up. Remove the password afterwards. |
| `SEED_DEMO` | Number of demo employees to create. |
| `SMTP_HOST` and related | Outgoing mail for password reset. Without it, the reset link is written to the API log. |
| `WEB_PORT`, `API_PORT`, `RECOMMENDER_PORT`, `MYSQL_PORT` | Host ports. |

Deployment guidance is in [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

## Running the tests

| Part | Command | Notes |
|---|---|---|
| Backend | `cd backend && mvn verify` | Unit tests run first, then integration tests against a real MySQL started by Testcontainers. Docker must be running. Without Docker the integration tests are skipped. |
| Recommender | `cd recommender && pip install -r requirements-dev.txt && python -m pytest` | Feature maths, weight validation, explanations, HTTP contract. |
| Frontend | `cd frontend && npm ci && npm test` | Components, forms, API client. |

The integration tests include role checks on every route, forged and reused tokens, access to other users' records, hostile input, and the capacity rule under concurrent requests. The continuous-integration workflow in `.github/workflows` runs all of these on every push.

## How the main rules work

### Capacity

Only accepted allocations hold weekly hours. Sending a request changes nothing about an employee's availability. When the employee accepts, one database transaction locks the employee's profile row, sums the hours of all overlapping accepted allocations, and rejects the acceptance if the total would exceed their weekly capacity. Locks are always taken in the same order (employee, project, allocation), so concurrent requests queue instead of deadlocking. A test fires six simultaneous requests for one person's ten free hours and asserts that exactly one succeeds.

### Ranking

Each candidate is scored on 15 features in four groups:

| Group | Features |
|---|---|
| Skill coverage | must-have exact, must-have related, must-have missing (penalty), nice-to-have exact, nice-to-have related, level shortfall (penalty), undocumented skills (penalty) |
| Text similarity (TF-IDF) | normalised similarity, raw similarity, headline match |
| Experience | experience fit, skill depth |
| Workload | availability fit, utilisation (penalty), start delay (penalty) |

The score is the weighted sum of the features, clipped to the range 0 to 1. The reward weights add up to 1 and penalties subtract from the total. The weights are design priors stored in `recommender/ranker/weights.json`. They are not fitted to hiring outcomes.

### Project plans

Each project gets its own plan, not a template. The generator reads the project description, detects the kind of project (web, API, machine learning, mobile, data, or tool), splits features into must, should, and could using the MoSCoW method, orders them by dependency (for example, sign-in before features that need an account), and adds a risk check for risky features such as payments or integrations. When start and end dates are given, lower-priority work is deferred first if it will not fit, and must-have work is never silently dropped. Each step carries reference links from a curated list. Hour estimates are rule-based judgement, not measurement.

## Project layout

```
backend/        Spring Boot API, Flyway migrations, tests
recommender/    Flask ranking service, evaluation script, tests
frontend/       React web application and nginx configuration
data/           Dataset provenance; raw archives go in data/raw (not committed)
docs/           Architecture, API, decisions, deployment, evaluation
deploy/         Production environment template
docker/         Container support files
.github/        CI, code scanning, dependency updates, templates
```

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [REST API](docs/API.md)
- [Design decisions and alternatives](docs/DECISIONS.md)
- [Deployment](docs/DEPLOYMENT.md)
- [Evaluation](docs/EVALUATION.md)
- [Production readiness and gaps](docs/ENTERPRISE.md)
- [Security policy and controls](SECURITY.md)
- [Data provenance](data/PROVENANCE.md)
- [Contributing](CONTRIBUTING.md)

## Known limitations

- The ranking weights are chosen by design and are not validated against real hiring outcomes. An optional learned layer is used only after enough accept and decline decisions exist and only if it beats the fixed weights on held-out data.
- The text-similarity component was evaluated on the TalentCLEF 2026 Task A English development set (nDCG@10 of 0.909 on 10 postings, a small sample). The skill and workload features have no public ground truth and are not evaluated. See [docs/EVALUATION.md](docs/EVALUATION.md).
- Plan hour estimates and dependency detection are rule-based and keyword-driven. Treat them as a starting point that the employer can edit.
- OCR is English only, limited to 8 pages and 90 seconds per document, and reads handwriting poorly.
- The rate limiter keeps its counters per API instance.
- Not included: single sign-on, e-mail verification, malware scanning of uploads, a key-management service, backups, monitoring and alerting, load testing, and an independent penetration test. See [docs/ENTERPRISE.md](docs/ENTERPRISE.md).

## License and data sources

Released under the MIT License, see [LICENSE](LICENSE). The ESCO, O*NET, GitHub Explore, and TalentCLEF datasets have their own terms, listed in [data/PROVENANCE.md](data/PROVENANCE.md).
