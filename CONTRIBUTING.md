# Contributing to the Fashion Backend

## Branch workflow

Never commit directly to `main`. Every change goes through a feature branch and a pull request.

```powershell
git switch main
git pull
git switch -c feat/product-search
```

Branch names:

- `feat/<short-name>` — new feature or endpoint
- `fix/<short-name>` — bug fix
- `chore/<short-name>` — tooling, CI, dependencies, docs
- `refactor/<short-name>` — code cleanup with no behavior change

When a feature also needs frontend changes, use the same branch name in both repos and link the two pull requests.

## Commit messages

Use conventional commits, one logical change per commit:

- `feat: add product search endpoint`
- `fix: reject negative stock adjustments`
- `chore: add CI workflow`
- `docs: document product search parameters`

## Before you push

```powershell
.\mvnw.cmd verify
```

CI runs the same command against a fresh Postgres 16 and Redis. If the change touches the database schema, add a new Flyway migration under `src/main/resources/db/migration` (for example `V23__add_product_search_index.sql`). Never edit a migration that has already been applied.

## Pull requests

- Keep PRs small and focused on one feature or fix.
- Fill in the PR template: what changed, why, how it was tested, API changes, migrations.
- Wait for the CI check to pass before merging.
- Delete the branch after merging.

## Code rules

- Keep the layering: `controllers` → `services` → `repository` / `models`.
- Put request DTOs in `dto/requests`, response DTOs in `dto/responses`, and map manually in `mappers`.
- Throw domain exceptions and let `GlobalExceptionHandler` build the error response.
- Update `API_DOCUMENTATION.md` whenever an endpoint, field, status code, or authorization rule changes.
- New business rules need tests. Unit tests go in `src/test/.../services`; integration tests use `@SpringBootTest` against Postgres and Redis.

## Database and secrets safety

- Compose pins Postgres to the external volume `e-commerce_pgdata`. Never run `docker compose down -v`.
- Integration tests run against a real database. Do not run them against data you care about; CI uses a throwaway database.
- Keep `ddl-auto=validate`. Schema changes only through Flyway migrations.
- Never commit `.env` files or secrets. Document required variables in `application.properties` / `.env.example`.
- Rate limits: login 5/min, register 3/min, payment-create 5/min, general 60/min. Update this list if rules change.

## Two-repo rule

If the API contract changes:

1. Merge the backend change first.
2. Update `API_DOCUMENTATION.md`.
3. Tell the frontend side (or update frontend types and API calls in the matching PR).
