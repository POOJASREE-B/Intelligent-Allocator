# Enterprise readiness

What is in place, and what is still missing. "Enterprise-style application layer" is a fair description; "enterprise-ready deployment" is not, until the
operational gaps at the bottom are closed.

## In place

| Area | What exists |
|---|---|
| Identity and access | JWT access tokens, rotating refresh tokens, three roles enforced with `@PreAuthorize`, role read from the database on every request, TOTP two-factor with recovery codes, password reset, sign out everywhere, immediate revocation on password change or deactivation |
| Data protection | AES-256-GCM for files, CV text, bios and 2FA secrets with key ids for rotation; export and erase my data |
| Auditability | Audit trail of who did what, when and from where; request ids in logs, responses and audit rows; no secrets in logs |
| Abuse resistance | Database-backed login throttling, per-account budgets, nginx per-address limits, body-size and slow-client limits, upload decompression and pixel limits, OCR in a separate process |
| Correctness under concurrency | Row locks in a fixed order at `READ COMMITTED`; integration test with six simultaneous requests |
| Operations | Docker images (non-root), compose files for development and production, health endpoints, Flyway migrations, start-up checks that refuse unsafe production settings, reminders |
| Delivery | CI for Java, Python and JavaScript, dependency and image scanning, CodeQL, Dependabot, whole-stack smoke test |
| Analytics | `/api/analytics/utilization` (capacity vs committed hours per week) and `/api/analytics/skills-gap` (what open projects ask for vs who has it), aggregates only |
| Documentation | Architecture, API reference, decision log with alternatives, deployment guide, evaluation with its limits |

## Missing (honest gaps)

* Single sign-on (SAML / OIDC) and e-mail verification of new accounts
* Malware scanning of uploads
* A shared rate-limit store (Redis) for several API instances
* A key-management service for `DATA_ENCRYPTION_KEY`; automated re-encryption of old data after rotation
* Backups, restore drills, monitoring and alerting (metrics are not exported yet)
* An independent penetration test
* Compliance paperwork (SOC 2, ISO 27001, GDPR records of processing)
* Tokens in browser storage rather than HttpOnly cookies
* Learning the ranking weights from real accept / decline outcomes (see `docs/DECISIONS.md`, "What would change these decisions")
* Load testing: no capacity figures have been measured

## Verification status

Unit tests run with `mvn verify` and pass locally. Integration tests need Docker (Testcontainers). Treat a green CI run (`ci.yml`), not this document, as evidence.
