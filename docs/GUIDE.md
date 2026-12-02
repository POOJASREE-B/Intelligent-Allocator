# Guide: how it works, what it does, how to run it

## Run it (Windows cmd, one line)

```
cd /d "C:\Users\pooja\Documents\intelligentAllocatorJava" && docker compose up --build -d
```

Open <http://localhost:3000>. API docs: <http://localhost:8088/docs>. Stop: `docker compose down`. Follow the API log: `docker compose logs -f api`.
Put the four archives in `data/raw/` first (see `data/raw/README.md`); without them the skills catalogue stays empty.

## How authentication works

* Sign-up creates an account with one role: EMPLOYEE or EMPLOYER. An ADMIN is created only at start-up from `ADMIN_EMAIL` / `ADMIN_PASSWORD`, never through the public sign-up.
* The password is stored only as an Argon2id hash. The password policy (length, upper, lower, digit, symbol) is checked on sign-up and reset.
* Signing in returns two tokens: a signed JWT access token (30 minutes) and an opaque refresh token. Only a hash of the refresh token is stored.
* Every request carries `Authorization: Bearer <access token>`. The server holds no session; the token says who you are and your role.
* When the access token expires the client swaps the refresh token for a new pair. The old refresh token stops working (rotation). Reusing an old one ends every session of that account.
* Optional two-factor sign-in with an authenticator app (TOTP).
* Wrong passwords are throttled per account and client, and the counter is kept in MySQL, so a restart does not reset it.
* Roles are enforced twice: URL rules in `SecurityConfig` (employer URLs, employee URLs) and `@PreAuthorize` on the methods. Ownership is checked in the service: another employer's problem or another employee's allocation answers 403/404.
* Errors come back as `{"detail": "..."}` and never include stack traces.

## Every feature

Employee
* Profile: headline, location, bio (encrypted), weekly capacity, open-to-work, available-from date.
* Skills with level 1-5, years of experience; levels from words ("advanced"), numbers, CEFR or years are converted, unreadable input becomes Intermediate and is flagged.
* Upload a resume, certificate or research paper (PDF, DOCX, images by OCR); only computing skills are found and added at Intermediate, flagged "level not set". The text and the file are stored encrypted.
* Requests page: accept or decline an employer's request. Accepting commits the hours and creates a plan.
* Plan: check tasks off, add or change tasks (the employer approves the new version), log extra work, comment on tasks.
* Planner: late, due today and coming tasks across all assignments. Weekly goals set by the employer, with proposed daily tasks and an explanation of the proposal.
* Notifications; account settings, password change and reset, two-factor.

Employer
* Post a problem: title, description, team size, hours per week, dates, required skills (must-have or nice-to-have, minimum level). Skills named in the description are suggested.
* Ranked candidates with a score and a plain explanation (matching skills, related skills, text similarity, level shortfall, missing must-haves).
* Send a request to a person. Nothing is reserved until they accept.
* Allocations list, cancel, complete (warns about unchecked tasks).
* Portfolio: every running project plus the 20 most recently completed ones, with plan status, progress, health and a "ready to complete" signal when every planned task is checked off.
* Plan: edit the plan directly at any time (tasks, days, hours); approve or request changes on an employee's own changes; see health and progress; CSV export.
* Weekly goals per allocation with hours that must not exceed the agreed hours.
* Analytics: aggregate utilisation and skills gap only, never names.

Admin
* User administration, the audit trail and catalogue information (see `docs/API.md` for the exact endpoints).

Catalogue
* Skills come only from published datasets (ESCO, O*NET, GitHub Explore), restricted to computing, passed through a quality gate (task phrases folded, sector/game/generic items removed, duplicates merged).
* Everyday-word names (Go, R, Swift, Spark, Design) need a capital letter and a skills context before they count.

- **Project blueprint.** While posting a problem, the page shows a step-by-step plan built from the brief: 1 project structure, 2 plan the key features, 3 build each feature, 4 test and review, 5 secure and release, 6 document and hand over. Each step has hours, a "done when" line and reference links (publisher documentation). The page recommends hours per week and weeks for the dates given, with a button to use them. Accepting an allocation turns the blueprint into the plan's tasks, each with its phase and links.
- **How the plan is made specific to each project.** (1) Priority: lines written "must", "optional" or "won't have" are respected; with no marks, the list is read as being in order of importance and split 60% Must, 20% Should, 20% Could of the effort (the DSDM/MoSCoW guideline). (2) Order: a feature that needs another comes after it (sign-in before "my orders", data before reports, orders before payment), and a provider inherits the priority of what needs it, so a Could item never blocks a Must item; Must comes before Should before Could, and the riskiest first. (3) A walking skeleton (one thin slice working end to end and deployed) comes before any feature. (4) A risky Must or Should feature (payments, outside services, real-time) gets a short proof-of-concept step first. (5) The project type (web app, API, machine learning, mobile, data pipeline, command-line tool) is read from the brief and changes the groundwork, checks and release steps. (6) If the dates and hours cannot hold everything, the Could and then the Should features are left for next time; Must features are never dropped, and if even they do not fit the page says so.
- **Priority in the live plan.** Every task from the blueprint carries Core, Must, Should or Could. When time is short the plan drops Could then Should steps and never the Must work. A plan can be completed when everything required is checked off; open Should/Could tasks do not block completion and are recorded as left for next time.
- **Honest limits of the blueprint.** The hours are an estimate by rule (8 h per feature, up to 16 for logins, payments, reports and similar; set-up time per skill; testing 35% of the build; 15% contingency; +10% per extra person up to +50%; 40 h a week as the sustained maximum). They are judgement, not measurement, and the employer can edit every task. Links are curated, re-checked daily on your server, and hidden only when they answer 404/410.

## How data is stored, and why

* MySQL 8.4; the schema is owned by Flyway migrations (V1-V4) and Hibernate never changes it.
* Passwords: Argon2id hashes. Refresh tokens and reset tokens: hashes only.
* Encrypted with AES-256-GCM (key from `DATA_ENCRYPTION_KEY`, bound to the column or file so values cannot be swapped): bio, document text, uploaded files.
* Not encrypted, because search and ranking need them: names, headlines, locations, skills, e-mail address. Use MySQL or disk encryption on a server (decision 14).
* Hours: only ACCEPTED allocations hold hours. Accepting re-checks the free hours under a lock taken in a fixed order (employee, problem, allocation), so two accepts cannot over-book a person.
* Plans: tasks with a day and quarter-hour estimate; at most hours/5 per day. The plan drafted on accept uses 85% of the capacity (15% slack): kick-off 5%, one package per must-have (nice-to-have 40% of that), integration and testing 15%, hand-over 7%. These shares are judgement, not measured; the employer edits them.
* Plan status: DRAFT, SUBMITTED, APPROVED, CHANGES_REQUESTED while the work runs; COMPLETED when the employer completes the project; CANCELLED when the allocation is cancelled. A closed plan is read-only and keeps a completion summary (tasks done, on time and late, hours spent against planned, variance against estimates).
* Plan history: every status change and notable event (drafted, submitted, approved, edited by either side, extra work, all tasks checked off, completed, cancelled) is appended to `plan_status_events` with who, when and from/to status. Both participants can read it; the application never edits or deletes a row.
* Extra work is stored as done tasks flagged `is_extra`: counted in hours spent and the timesheet, never in percent complete or plan health.
* Every decision, the alternatives and the weak points: `docs/DECISIONS.md`.

## Sample test case: Post a Problem

Sign in as an employer, open Post a Problem, enter:

| Field | Value |
|---|---|
| Title | Order tracking API |
| Description | Build a REST API for order tracking in Java with Spring Boot and MySQL. Secure it with JWT authentication, package it with Docker and cover it with JUnit tests. |
| Team size | 1 |
| Hours per week | 20 |
| Start / end date | next Monday / four weeks later |
| Required skills | Spring Boot (must-have, level 4), MySQL (must-have, level 3), Docker (nice-to-have, level 2) |

Expected:
1. The problem is saved and listed; the three skills are attached with their importance and level.
2. Skills suggested from the description are computing skills only (for example Spring Boot, MySQL, JWT, REST API, Docker). Words like "build", "secure", "package" or "cover" are never suggested. Which exact names appear depends on the imported catalogue; JUnit is absent unless a dataset lists it.
3. Ranked candidates appear with an explanation for each.
4. Requesting one person leaves their free hours unchanged; after they accept, their free hours drop by 20 and a plan with a kick-off task first and hand-over last, all on weekdays, exists.

Negative cases to try (each should be refused with a reason, not an error page): a title under 3 characters; a description under 10 characters; hours 0 or 81; end date before start date; team size 0; a nice-to-have skill level 6; a title consisting only of a control character.
