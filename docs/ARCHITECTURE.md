# Architecture

## Runtime

```mermaid
flowchart LR
  B[Browser] --> N[nginx :80<br/>React build, security headers, edge rate limits]
  N -->|/api/*| A[Spring Boot API :8080]
  A --> M[(MySQL 8.4)]
  A -->|X-Internal-Token| F[Flask recommender :5000]
  A -. process + timeout .-> T[tesseract]
  A -. read-only mount .-> D[(data/raw archives)]
```

Only nginx is reachable from outside in production. The API reaches MySQL, the recommender and Tesseract; the recommender keeps nothing and
receives only what one ranking needs.

## Backend packages (`backend/src/main/java/com/intelligentallocator`)

| Package | Responsibility |
|---|---|
| `web` | 12 REST controllers, rate-limit annotation and interceptor, request parsing helpers |
| `service` | Business rules: auth, allocation workflow, plans, documents, matching, analytics, reminders, audit, MFA, text extraction and OCR, start-up admin and demo data |
| `security` | JWT filter and service, request-id filter, `Vault` (AES-GCM), Spring Security configuration |
| `domain`, `repository` | JPA entities and Spring Data repositories (schema owned by Flyway) |
| `dto` | Request and response records (snake_case JSON) |
| `matching` | Recommender client, built-in fallback ranker, ranking model description. `RankerModelService` collects accept/decline outcomes, asks the recommender to train (`/v1/train`) and stores the adopted model in `ranker_models` (migration V2); rankings send it along and the recommender ignores a broken one |
| `catalog` | ESCO and O*NET import and the in-memory skill index (search, aliases, relatedness) |
| `config`, `exception`, `util` | Typed configuration, production start-up checks, error mapping, text and level normalisation |

## The allocation transaction

```mermaid
sequenceDiagram
  participant E as Employer
  participant A as API
  participant R as Recommender
  participant DB as MySQL
  E->>A: POST /api/problems/{id}/allocations
  A->>DB: short read-only transaction (cheap checks, ranking inputs)
  A->>R: rank (outside any lock) - snapshot of why this person was suggested
  A->>DB: BEGIN
  A->>DB: SELECT ... FOR UPDATE employee profile
  A->>DB: SELECT ... FOR UPDATE problem
  A->>DB: sum hours of overlapping PROPOSED/ACCEPTED allocations
  alt committed + requested > capacity
    A->>DB: ROLLBACK
    A-->>E: 409 Not enough free capacity
  else fits
    A->>DB: INSERT allocation, notification
    A->>DB: COMMIT
    A-->>E: 201
  end
```

The ranking call happens before the locks so a slow recommender never holds a database lock. Overlap is conservative: two allocations whose dates touch
the same week are summed even if they fall on different weekdays.

## Request pipeline

`ClientContextFilter` (request id, client address) -> `JwtAuthFilter` (token check, role read from the database) -> `@PreAuthorize` role check ->
`RateLimitInterceptor` (per account) -> controller -> service (ownership check on every id) -> repository. Failures become `{"detail": ...}` in
`GlobalExceptionHandler`; unexpected errors return a generic message and the request id.

## Data

Schema in `backend/src/main/resources/db/migration` (Flyway). Skills catalogue tables are public data; everything about people is in `users`,
`employee_profiles`, `employee_skills`, `documents`. Uploaded files are encrypted on disk under `DATA_DIR/uploads/<user>/`. Bios, extracted CV text and TOTP secrets are encrypted
in their columns.

## Background work

* Catalogue import on first start (`CatalogBootstrap`).
* Hourly reminders (`ReminderService`): overdue tasks to employees, plans waiting for a decision to employers; at most one per subject per day.
* Optional demo data (`DemoSeeder`) and first administrator (`AdminBootstrap`) at start-up.
