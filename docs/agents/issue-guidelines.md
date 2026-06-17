# Agentic Issue Guidelines

An agentic issue is a small, verifiable task with an explicit contract. The goal is to make AI-assisted implementation reviewable rather than vibe-coded.

## Required sections

### Context

Explain why the issue exists. Link relevant specs, ADRs, or prior issues.

### Goal

State the externally observable behavior to achieve.

### Non-goals

List explicit exclusions. This prevents opportunistic refactors and scope expansion.

### Requirements

Use numbered requirements:

```md
- R1: ...
- R2: ...
```

### Test contract

State which tests must be added or changed before implementation:

```md
- T1: ...
- T2: ...
```

The test contract should be behavior-focused and should prove the issue requirements.

### Relevant files

List likely files or areas to inspect/change.

Also list files or areas to avoid unless the agent stops and explains why they are needed.

### Implementation constraints

Include local constraints such as:

- keep the diff small and focused;
- do not perform unrelated refactors;
- do not change public APIs unless explicitly required;
- do not add dependencies unless explicitly required;
- respect `CONTEXT.md` and relevant ADRs;
- preserve existing behavior unless contradicted by requirements.

### Verification

Every issue should require full non-regression verification:

```bash
./mvnw clean verify
./mvnw verify -Pintegration-tests
```

If the environment cannot run a command, the agent must report the reason and the narrower verification used.

### Done when

Use a checklist:

```md
- [ ] Tests fail before implementation where applicable.
- [ ] Tests pass after implementation.
- [ ] Full verification commands were run or explicitly justified if skipped.
- [ ] No unrelated files changed.
- [ ] Public API/schema/config/docs updated if changed.
- [ ] Final report explains changed files, verification, risks, and tradeoffs.
```

## Stop conditions

An agent should stop and report instead of continuing if:

- the requirement conflicts with `CONTEXT.md` or an ADR;
- a public API, schema, or dependency change appears necessary but is not in scope;
- meaningful tests cannot be written before implementation;
- more files need changes than the issue implies;
- the task depends on an unstated product or architecture decision;
- the implementation would require realtime/intraday prices, FX conversion, Redis, streaming, or fixed-income analytics unless explicitly required and ADR-backed.
