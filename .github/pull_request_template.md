## What changed

<!-- One or two sentences describing what this PR does. -->

## Why

<!-- Link the issue or explain the problem this solves. -->

## How it was tested

<!-- e.g. ./mvnw verify, manual requests, new tests added -->

## API changes

<!-- New/changed endpoints, request/response shapes, error codes. Write "None" if not applicable. -->

## Database migrations

<!-- Flyway version(s) added. Write "None" if not applicable. -->

## Checklist

- [ ] `./mvnw verify` passes
- [ ] New/changed business rules have tests
- [ ] `API_DOCUMENTATION.md` updated if the API contract changed
- [ ] Migrations only added as new Flyway files, never edited old ones
- [ ] No secrets or `.env` values committed
- [ ] Compose volume `e-commerce_pgdata` was not touched destructively
