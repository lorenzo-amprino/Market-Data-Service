# AGENTS.md

## Project overview

Market Data Service is a Java 25 / Spring Boot backend for canonical market reference data and historical market information. PostgreSQL is the source of truth for canonical Financial Instruments, Listings, daily Observed Prices, provider provenance, Universe membership, and related market data.

## Common commands

- Build and run full unit/non-regression checks: `./mvnw clean verify`
- Run integration tests: `./mvnw verify -Pintegration-tests`
- Start local PostgreSQL: `docker compose up -d postgres`
- Stop local PostgreSQL: `docker compose down`
- Run locally against PostgreSQL: `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`

Agents must run both verification commands before reporting completion whenever the environment allows it. If a command cannot be run, report the reason and the narrower verification performed instead.

## Architecture rules

- HTTP API boundaries belong under `src/main/java/com/lamprino/marketdata/api/`.
- Use-case orchestration belongs under `src/main/java/com/lamprino/marketdata/application/`.
- Domain model and repository abstractions belong under `src/main/java/com/lamprino/marketdata/domain/`.
- PostgreSQL adapters belong under `src/main/java/com/lamprino/marketdata/persistence/`.
- Data Provider integrations belong under `src/main/java/com/lamprino/marketdata/provider/`.
- Canonical read APIs must use local PostgreSQL data and must not call external Data Providers synchronously.
- Keep Financial Instrument facts separate from Listing facts.
- Respect `CONTEXT.md` and existing ADRs under `docs/adr/`.
- Do not introduce realtime/intraday prices, FX conversion, Redis, streaming, or fixed-income analytics unless explicitly required and ADR-backed.

## Testing rules

- Use TDD by default for features and bug fixes.
- Start bug fixes with a failing regression test when feasible.
- Prefer behavior-focused tests through public interfaces.
- Use Testcontainers PostgreSQL for database integration behavior.
- Mock only external boundaries such as Data Providers, clocks, HTTP clients, or unavailable infrastructure.
- See `docs/agents/testing-guidelines.md` and `docs/agents/development.md`.

## Working rules

- Keep diffs small and issue-scoped.
- Do not perform unrelated refactors.
- Do not change public APIs, database schema, configuration, or dependencies unless the issue requires it.
- Do not commit secrets, local credentials, generated build output, or provider API keys.
- If public API, schema, configuration, or domain behavior changes, update the relevant docs or ADRs.
- Open a Pull Request for issue work; do not merge directly to `main`.

## Stop conditions

Stop and report instead of continuing if:

- the requirement conflicts with `CONTEXT.md` or an ADR;
- a public API, schema, dependency, or architecture change appears necessary but is not in scope;
- meaningful tests cannot be written before implementation;
- the task depends on an unstated product or architecture decision;
- changes would exceed the issue scope or require broad refactoring.

## Agent skills

### Issue tracker

Issues live in GitHub Issues for `lorenzo-amprino/Market-Data-Service`; use the `gh` CLI. See `docs/agents/issue-tracker.md`.

### GitFlow

Every issue must be developed on its own branch and completed through a Pull Request. Use `feature/<issue-number>-<issue-name>` for features and `bug/<issue-number>-<issue-name>` for bug fixes. See `docs/agents/gitflow.md`.

### Development guidelines

When implementing issues, follow TDD by default and apply the repository's code quality guidelines: KISS, YAGNI, DRY, pragmatic SOLID, behavior-focused tests, and domain/ADR consistency. See `docs/agents/development.md`.

### Issue quality

Agentic issues should include goal, context, non-goals, requirements, test contract, relevant files, implementation constraints, verification commands, and definition of done. See `docs/agents/issue-guidelines.md`.

### PR review

Review agent-authored PRs as a skeptical senior engineer. See `docs/agents/pr-review-rubric.md`.

### Triage labels

Use the default triage label vocabulary: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context repo: read root `CONTEXT.md` and relevant ADRs under `docs/adr/`. See `docs/agents/domain.md`.
