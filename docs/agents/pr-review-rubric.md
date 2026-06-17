# Pull Request Review Rubric for Agentic Changes

Review agent-authored changes as a skeptical senior engineer. Assume the implementation may be subtly wrong.

## Requirements coverage

Check:

- every stated requirement is covered;
- non-goals are respected;
- behavior matches the issue, `CONTEXT.md`, and relevant ADRs;
- no unstated product or architecture decision was smuggled into the diff.

## Tests

Check:

- tests prove externally observable behavior, not implementation details;
- tests would fail against the previous implementation when applicable;
- important edge cases are covered;
- persistence behavior is covered with Testcontainers where relevant;
- mocks are limited to appropriate external boundaries.

## Architecture and domain boundaries

Check:

- HTTP/API concerns remain under `api/`;
- use-case orchestration remains under `application/`;
- domain model and repository abstractions remain under `domain/`;
- PostgreSQL adapters remain under `persistence/`;
- Data Provider integrations remain under `provider/`;
- canonical read APIs do not call external Data Providers synchronously;
- Financial Instrument facts remain separate from Listing facts;
- ADRs are respected.

## Compatibility

Check whether the PR changes:

- public HTTP APIs;
- database schema or migrations;
- configuration or environment variables;
- dependencies;
- documented domain language.

If yes, verify the change is required by the issue and documented.

## Diff hygiene

Check:

- diff is small and issue-scoped;
- no opportunistic refactor;
- no generated build output, secrets, local config, or unrelated files;
- names use the domain vocabulary from `CONTEXT.md`.

## Verification evidence

The PR should report results for:

```bash
./mvnw clean verify
./mvnw verify -Pintegration-tests
```

If a command was not run, the PR must explain why.

## Output format

Use this structure for review feedback:

```md
## Summary

## Blocking issues

## Non-blocking suggestions

## Missing tests

## Questions

## Recommendation
approve / request changes
```
