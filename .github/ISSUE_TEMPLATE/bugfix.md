---
name: Bug fix
about: Small, testable bug fix suitable for an AI agent
title: ""
labels: needs-triage
---

## Context

Describe the bug and why it matters. Link reports, logs, or related issues if available.

## Current behavior

What happens now.

## Expected behavior

What should happen instead.

## Non-goals

- ...

## Reproduction

Steps or scenario:

1. ...
2. ...

## Test contract

Before implementation, add or update a regression test proving:

- T1:
- T2:

## Relevant files

Likely:

- ...

Avoid unless necessary:

- ...

## Implementation constraints

- Fix the smallest behavior that explains the bug.
- Do not perform unrelated refactors.
- Do not change public APIs unless explicitly required.
- Do not add dependencies unless explicitly required.
- Respect `CONTEXT.md` and relevant ADRs.
- Preserve existing behavior outside the regression.
- Stop if the expected behavior requires a product or architecture decision.

## Verification

Run:

```bash
./mvnw clean verify
./mvnw verify -Pintegration-tests
```

If a command cannot be run, explain why in the final report.

## Done when

- [ ] Regression test fails before implementation where feasible.
- [ ] Regression test passes after implementation.
- [ ] Full verification commands were run or explicitly justified if skipped.
- [ ] No unrelated files changed.
- [ ] Public API/schema/config/docs updated if changed.
- [ ] Final report explains root cause, changed files, tests, risks, and tradeoffs.
