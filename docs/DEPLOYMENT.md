# Deploying

Production runs four containers from `docker-compose.prod.yml`: **mysql** (private, no published port), **recommender** (private), **backend** (Spring Boot, profile
`production`) and **web** (nginx serving the built app and forwarding `/api`). The browser only talks to nginx, so there is no CORS to configure.

## 1. Once

Requirements: Docker with the compose plugin, about 3 GB RAM, the project folder including `data/raw` (the three archives, see `data/raw/README.md`).

```powershell
Copy-Item deploy/production.env.example deploy/production.env
```

Fill in every value in `deploy/production.env`. Generate each secret with
`docker run --rm python:3.12-slim python -c "import secrets,base64;print(secrets.token_urlsafe(48));print(base64.urlsafe_b64encode(secrets.token_bytes(32)).decode())"`
(first line for `JWT_SECRET`, second for `DATA_ENCRYPTION_KEY`; use a different random value for every password and token).

* `PUBLIC_URL`: the address people open, for example `https://allocator.example.com` (password-reset links point here).
* `DATA_ENCRYPTION_KEY`: keep a copy **apart from the database backups**. Without it uploaded files and bios cannot be read.
* `SMTP_*`: outgoing mail for password resets. Without `SMTP_HOST` the reset link is only written to the API log and people cannot recover their password.
* `ADMIN_EMAIL` / `ADMIN_PASSWORD`: creates the first administrator at start-up if that e-mail is new. Remove `ADMIN_PASSWORD` afterwards.

## 2. Start (one line)

```powershell
docker compose -f docker-compose.prod.yml --env-file deploy/production.env up -d --build
```

The first start takes a few minutes (build, then the ESCO and O*NET import). Watch it with `docker compose -f docker-compose.prod.yml logs -f backend`; the site is
ready when `http://SERVER/api/health` returns `{"status":"ok"}`. The API refuses to start in production if the JWT secret is short, the encryption key is missing,
the database still uses the development password, or a URL points at localhost. The error lists exactly which.

## 3. HTTPS

nginx here speaks plain HTTP. Put TLS in front, for example Caddy on the same host (certificates are automatic):

```
allocator.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

and set `WEB_PORT=8080` in `production.env`. Without TLS, passwords and tokens cross the network in clear text: do not expose the plain-HTTP port to the internet.

## 4. Operating it

| Task | Command |
|---|---|
| Logs | `docker compose -f docker-compose.prod.yml logs -f backend` |
| Update | `git pull`, then the start command again; migrations run automatically |
| Back up the database | `docker compose -f docker-compose.prod.yml exec mysql sh -c 'mysqldump -uallocator -p"$MYSQL_PASSWORD" intelligent_allocator' > backup.sql` |
| Back up uploads | copy the `backend_data` volume (documents are encrypted files on disk, not rows) |
| Rotate the encryption key | set `DATA_ENCRYPTION_KEY=<new>,<old>` and restart: new data uses the first key, old data still decrypts with the second. Keep `<old>` until nothing depends on it |

## 5. Before real users arrive

* **Several API containers:** uploads live on one volume and the rate limiter is per instance. Use shared storage and a shared limiter first.
* Virus scanning of uploads, scheduled backups, monitoring and alerts are not included (`docs/ENTERPRISE.md`).
* **Logs contain no passwords or tokens;** unhandled errors are logged with a stack trace and shown to the user as a generic message plus a request id.
* The Compose files were not run by the author before publishing; the first `up --build` is their first test (CI also boots the development stack).
