# Testing Guidelines for Agents

These guidelines define the local testing contract for agentic work in this repository. They complement `docs/agents/development.md`.

## Default approach

Use TDD for features and bug fixes unless the task is documentation-only or pure configuration.

Preferred loop:

1. Identify one externally observable behavior.
2. Write or update one failing test for that behavior.
3. Implement the smallest production change that makes it pass.
4. Run the focused test.
5. Repeat for the next behavior.
6. Run the full non-regression verification before reporting completion.

## Test contract in issues

Every implementation issue intended for an agent must include a test contract.

The test contract should state which tests must be added or changed before implementation, for example:

- API behavior to prove;
- domain/application behavior to prove;
- persistence constraints to prove;
- regression scenario for a bug;
- edge cases that must not be missed.

If the agent cannot write a meaningful test before implementation, it must stop and report why.

## Test style

Prefer behavior-focused tests through public interfaces.

Prefer:

- API/integration tests for service behavior;
- application/domain tests for use-case and policy behavior;
- repository or integration tests for persistence guarantees that matter externally;
- Testcontainers PostgreSQL for database integration behavior.

Avoid:

- testing private methods;
- asserting internal call counts or call order;
- mocking domain objects;
- querying database internals when a public read path proves the behavior;
- snapshot or fixture updates without an explanation.

## Mocking

Mocks and stubs are acceptable mainly at external boundaries:

- Data Provider adapters;
- clocks;
- HTTP/network clients;
- unavailable infrastructure.

Do not mock internal collaborators just to match the current implementation structure.

## Non-regression verification

Before reporting completion, agents must run the full verification commands whenever the environment allows it:

```bash
./mvnw clean verify
./mvnw verify -Pintegration-tests
```

If a command cannot be run, the final report must say which command was skipped, why, and what narrower verification was run instead.
