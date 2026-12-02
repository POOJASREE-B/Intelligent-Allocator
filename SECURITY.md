# Security

## Reporting a vulnerability

Please do **not** open a public issue. Use GitHub's private vulnerability reporting ("Security" tab, "Report a vulnerability") on this
repository, or e-mail the maintainer at the address on the maintainer's GitHub profile. Include the steps to reproduce and, if you have it,
the `X-Request-ID` header of the failing request: it finds the exact log lines and audit entries. You will get an answer within 7 days.

## What is protected, and how

| Area | Control | Where |
|---|---|---|
| Passwords | Argon2id; 8-128 characters with upper case, lower case, digit and symbol; constant-time check also for unknown e-mails | `SecurityConfig`, `PasswordPolicy`, `AuthService` |
| Sessions | 30-minute JWT access tokens (algorithm pinned to HS256, issuer, type and an expiry are required) and single-use, rotating refresh tokens stored only as SHA-256 hashes. Reuse of a used refresh token ends every session of that user | `JwtService`, `TokenService`, `AuthService` |
| Revocation | Every access token carries the account's `token_version`. Password change, reset, "sign out everywhere" and deactivation bump it, so old tokens stop working at once | `JwtAuthFilter` |
| Roles | `EMPLOYEE`, `EMPLOYER`, `ADMIN`. Role areas are fenced at the URL level (so a wrong-role caller is refused before its body is read) and again with `@PreAuthorize` on each method. The role is read from the database on every request, never from the token. Sign-up cannot create an administrator. Administrators manage accounts and read the audit trail but cannot open CVs or documents | `@PreAuthorize`, `AdminBootstrap` |
| Object access | Every query that reaches a record by id is scoped to its owner; another owner's id answers 404 | `*Service`, `AccessControlIT` |
| Brute force | Failed sign-ins, sign-ups, reset requests and password changes are counted in MySQL (shared by every instance, survives restarts) | `AuthThrottle`, `auth_attempts` |
| Account recovery | One-time reset link (30 minutes), stored hashed, newer link cancels older ones, same answer for known and unknown addresses, token carried in the URL fragment | `AuthService`, `MailService` |
| Two-factor | TOTP (RFC 6238, tested against the RFC vectors) with hashed recovery codes; secret encrypted at rest | `MfaService`, `TotpTest` |
| Data at rest | Uploaded files, extracted CV text, bios and 2FA secrets use AES-256-GCM (`DATA_ENCRYPTION_KEY`, separate from the JWT secret). Each value is bound to its own column or file, so a copied or swapped value fails to decrypt. Several keys can be listed to rotate: the first encrypts, all decrypt | `Vault`, `DocumentTextConverter`, `ProfileBioConverter`, `EncryptionMigration` |
| Audit trail | Who did what, when, from which address and request id; written in its own transaction so refused actions are recorded; never stores passwords, tokens or bodies | `AuditService`, `AuditWriter` |
| Privacy rights | Download all of my data; erase my account (password required) | `AccountService` |
| Abuse limits | Per-account request budgets (`@RateLimit`) in the API; per-address limits, body-size and slow-client limits at the nginx edge | `RateLimitInterceptor`, `frontend/nginx.conf` |
| Uploads | Only a resume, certificate or research paper with skills in it is kept (rule-based type check, refusals leave no file or row); size limit enforced by the multipart parser and again after reading, file type decided from the content (magic bytes) rather than the name, decompression and pixel limits, OCR in a separate process with hard timeouts, files served as attachments | `DocumentService`, `TextExtractor`, `OcrService` |
| Browser and API headers | CSP limited to same origin (`default-src 'none'` on API responses), `X-Frame-Options: DENY`, `nosniff`, `no-referrer`, permissions policy, `Cache-Control: no-store` on every API response, HSTS behind HTTPS | `nginx.conf`, `SecurityHeadersFilter` |
| Request size | JSON bodies over 2 MB are refused with 413 before they are read; uploads are capped at the configured size; absurd paging and long query strings answer 4xx | `BodyLimitFilter`, `Q` |
| Logs | JSON logs in production (one object per line, so hostile text cannot forge a log line), each with the request id | `logback-spring.xml`, `ClientContextFilter` |
| Surface | Swagger UI and the OpenAPI schema are off in the `production` profile; unhandled errors return a generic message plus a request id | `application-production.yml`, `GlobalExceptionHandler` |
| Configuration | In production the API refuses to start with a short JWT secret, no encryption key, the development database password, or localhost URLs | `StartupChecks` |
| Containers | Non-root users, dropped capabilities, `no-new-privileges`, only the web container publishes a port in production | `docker-compose.prod.yml` |
| Supply chain | Dependabot, `npm audit`, `pip-audit`, Trivy (dependencies and images) and CodeQL on every push and weekly | `.github/` |

## Attack tests

`backend/src/test/.../integration` holds attacker-style suites that run against the real application and a real MySQL: `PentestIT` (every documented route probed anonymously, with the wrong role and
with ~30 forged or malformed tokens, security headers, error bodies free of internals, password-guessing throttle), `IdorIT` (a valid user guessing another user's ids on documents, skills,
problems, allocations, plans and notifications), `DosIT` (oversized and deeply nested bodies, paging bombs, decompression bombs, document limit, parallel load), `HostileInputIT` (SQL, markup,
control characters, path and header injection in text and file names, spoofed files, downloads that cannot become pages) and `EncryptionIT` (files, bios and extracted text are ciphertext on disk and in the
database; swapped or altered values are refused).

## Honest limits

* These suites were written without being able to run them (the build environment had no Maven Central). They have not yet been run against this code: the first `mvn verify` may show failures that are either a
  test mistake or a real defect. Treat a failure as information, not as a nuisance.

* **CI is the source of truth.** Look at the latest run before trusting a claim in this file. The integration tests (`backend/src/test/.../integration`) check role separation, forged tokens, refresh-token reuse and the
  capacity rule under concurrency against a real MySQL.
* No independent penetration test has been done.
* Tokens live in browser storage, so a cross-site-scripting bug would expose them; the strict CSP is the mitigation.
* No malware scanning of uploads, no single sign-on or e-mail verification, no key-management service for `DATA_ENCRYPTION_KEY`, no shared
  (Redis) rate-limit store: the in-memory budgets are per instance.
* Backups, monitoring and alerting are the operator's job. See `docs/DEPLOYMENT.md` and `docs/ENTERPRISE.md`.
