---
name: Agentic feature
about: Small, testable feature suitable for an AI agent
title: ""
labels: needs-triage
---

## Context

Why this exists. Link the relevant spec, ADR, or prior issue if available.

## Goal

Observable behavior to achieve.

## Non-goals

- ...

## Requirements

- R1:
- R2:

## Test contract

Before implementation, add or update tests proving:

- T1:
- T2:

## Relevant files

Likely:

- ...

Avoid unless necessary:

- ...

## Implementation constraints

- Keep the diff small and focused.
- Do not perform unrelated refactors.
- Do not change public APIs unless explicitly required.
- Do not add dependencies unless explicitly required.
- Respect `CONTEXT.md` and relevant ADRs.
- Preserve existing behavior unless contradicted by requirements.
- Stop if a product or architecture decision is missing.

## Verification

Run:

```bash
./mvnw clean verify
./mvnw verify -Pintegration-tests
```

If a command cannot be run, explain why in the final report.

## Done when

- [ ] Tests fail before implementation where applicable.
- [ ] Tests pass after implementation.
- [ ] Full verification commands were run or explicitly justified if skipped.
- [ ] No unrelated files changed.
- [ ] Public API/schema/config/docs updated if changed.
- [ ] Final report explains changed files, tests, risks, and tradeoffs.
