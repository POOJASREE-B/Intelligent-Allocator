# REST API

Generated from the controllers (`backend/src/main/java/.../web`). The interactive version is Swagger UI at `/docs` when the API runs in development; it is switched off in production.

Conventions: JSON in `snake_case`; errors are `{"detail": "..."}`; every response carries `X-Request-ID`; `Authorization: Bearer <access token>` on every route except the public ones. Limits in the last column are per signed-in account.

**78 endpoints.**


## Account

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/account/export` | any signed-in user | 5/min (export) |
| DELETE | `/api/account` | any signed-in user |  |
| GET | `/api/account/mfa` | any signed-in user | 20/min (mfa) |
| POST | `/api/account/mfa/setup` | any signed-in user | 20/min (mfa) |
| POST | `/api/account/mfa/enable` | any signed-in user | 20/min (mfa) |
| POST | `/api/account/mfa/recovery-codes` | any signed-in user | 20/min (mfa) |
| POST | `/api/account/mfa/disable` | any signed-in user | 20/min (mfa) |

## Admin

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/admin/summary` | admin |  |
| GET | `/api/admin/users` | admin |  |
| POST | `/api/admin/users/{id}/deactivate` | admin |  |
| POST | `/api/admin/users/{id}/reactivate` | admin |  |
| POST | `/api/admin/users/{id}/reset-two-factor` | admin |  |
| GET | `/api/admin/audit` | admin |  |
| GET | `/api/admin/ranker` | admin | status of the learned ranking layer: outcomes collected, whether a model is adopted, why not |
| POST | `/api/admin/ranker/train` | admin | 6/min (ranker-train); trains on accept/decline outcomes and adopts the model only if it passes both held-out checks |

## Analytics

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/analytics/utilization` | employer or admin |  |
| GET | `/api/analytics/skills-gap` | employer or admin |  |

## Auth

| Method | Path | Who | Limit |
|---|---|---|---|
| POST | `/api/auth/register` | public |  |
| POST | `/api/auth/login` | public |  |
| POST | `/api/auth/refresh` | public |  |
| POST | `/api/auth/logout` | public |  |
| GET | `/api/auth/me` | any signed-in user |  |
| POST | `/api/auth/change-password` | any signed-in user |  |
| POST | `/api/auth/logout-all` | any signed-in user |  |
| POST | `/api/auth/forgot-password` | public |  |
| POST | `/api/auth/reset-password` | public |  |

## Catalog

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/catalog/info` | any signed-in user |  |
| GET | `/api/catalog/skills/search` | any signed-in user | 300/min (search) |
| GET | `/api/catalog/skills/{id}` | any signed-in user |  |
| POST | `/api/catalog/extract` | any signed-in user | 60/min (extract) |

## Directory

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/employees` | employer | 120/min (directory) |
| GET | `/api/employees/{id}` | employer |  |
| GET | `/api/employees/{id}/documents/{documentId}/download` | employer |  |

## Employer

| Method | Path | Who | Limit |
|---|---|---|---|
| POST | `/api/problems` | employer |  |
| GET | `/api/problems` | employer |  |
| GET | `/api/problems/{id}` | employer |  |
| PUT | `/api/problems/{id}` | employer |  |
| DELETE | `/api/problems/{id}` | employer |  |
| POST | `/api/matching/preview` | employer | 60/min (match) |
| GET | `/api/problems/{id}/matches` | employer | 60/min (match) |
| POST | `/api/problems/{id}/allocations` | employer |  |
| GET | `/api/problems/{id}/allocations` | employer |  |
| GET | `/api/allocations` | employer |  |
| POST | `/api/allocations/{id}/cancel` | employer |  |
| POST | `/api/allocations/{id}/complete` | employer |  |
| GET | `/api/employer/summary` | employer |  |

## Health

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/health` | public |  |

## Me

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/me/profile` | employee |  |
| PUT | `/api/me/profile` | employee |  |
| GET | `/api/me/summary` | employee |  |
| GET | `/api/me/skills` | employee |  |
| POST | `/api/me/skills` | employee |  |
| PUT | `/api/me/skills/{id}` | employee |  |
| DELETE | `/api/me/skills/{id}` | employee |  |
| GET | `/api/me/documents` | employee |  |
| POST | `/api/me/documents` | employee | 20/min (upload) |
| GET | `/api/me/documents/{id}` | employee |  |
| PATCH | `/api/me/documents/{id}` | employee |  |
| DELETE | `/api/me/documents/{id}` | employee |  |
| GET | `/api/me/documents/{id}/download` | employee |  |
| GET | `/api/me/suggestions` | employee |  |
| GET | `/api/me/allocations` | employee |  |
| POST | `/api/me/allocations/{id}/respond` | employee |  |

## Notification

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/notifications` | any signed-in user |  |
| POST | `/api/notifications/read-all` | any signed-in user |  |
| POST | `/api/notifications/{id}/read` | any signed-in user |  |

## Plan

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/allocations/{id}/plan` | any signed-in user |  |
| POST | `/api/allocations/{id}/plan/tasks` | any signed-in user |  |
| PATCH | `/api/allocations/{id}/plan/tasks/{taskId}` | any signed-in user |  |
| DELETE | `/api/allocations/{id}/plan/tasks/{taskId}` | any signed-in user |  |
| POST | `/api/allocations/{id}/plan/schedule` | any signed-in user |  |
| POST | `/api/allocations/{id}/plan/extra` | employee | Log extra, already finished work (`title`, `hours_spent`, optional `day`); recorded as done, shown beside the plan, not counted in percent or health |
| GET | `/api/allocations/{id}/plan/history` | the employee and the employer of that allocation | Append-only trail of the plan: event, from and to status, actor, note, time |
| POST | `/api/allocations/{id}/plan/submit` | any signed-in user |  |
| POST | `/api/allocations/{id}/plan/review` | employer |  |
| POST | `/api/allocations/{id}/plan/tasks/{taskId}/check-in` | any signed-in user |  |
| GET | `/api/me/planner` | employee |  |
| GET | `/api/plans/overview` | employer |  |
| GET | `/api/allocations/{id}/plan/export.csv` | any signed-in user |  |
| GET | `/api/allocations/{id}/plan/tasks/{taskId}/comments` | any signed-in user |  |
| POST | `/api/allocations/{id}/plan/tasks/{taskId}/comments` | any signed-in user |  |

## Weeks

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/allocations/{id}/weeks` | the employer and the employee of the allocation |  |
| POST | `/api/allocations/{id}/weeks/propose` | employer |  |
| POST | `/api/allocations/{id}/weeks/goals` | employer |  |
| PATCH | `/api/allocations/{id}/weeks/goals/{goalId}` | employer |  |
| DELETE | `/api/allocations/{id}/weeks/goals/{goalId}` | employer |  |
| POST | `/api/allocations/{id}/weeks/propose-tasks` | employee |  |

## Ranking

| Method | Path | Who | Limit |
|---|---|---|---|
| GET | `/api/ranking-model` | any signed-in user |  |

### Blueprint (employer only)
- `POST /api/problems/blueprint-preview` - body is the problem form; returns `features`, `phases[].steps[]` (title, description, done_when, hours, sources), `subtotal_hours`, `contingency_hours`, `total_hours`, `hours_per_person`, `recommended_hours_per_week`, `recommended_weeks`, `window_weeks`, `fits_window`, `notes`, `basis`. Saves nothing.
- `GET /api/problems/{id}/blueprint` - the same for a stored problem you own.
- Plan tasks now carry `phase` and `sources`.

### Blueprint additions
- Blueprint now has `archetype` and `features[]` (`title`, `priority` MUST/SHOULD/COULD/WONT, `hours`, `risky`, `depends_on[]`, `included`, `note`); each step has `priority` (ESSENTIAL/MUST/SHOULD/COULD).
- Plan tasks carry `priority`; plan `completion` has `optional_open` (open Should/Could tasks, which do not block completion).
- Dates must be between the years 2000 and 2100 and a project lasts at most five years (422 otherwise).
