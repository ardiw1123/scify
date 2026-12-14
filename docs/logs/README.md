# Scify Implementation Logs

Append-only chronological record of completed work and handoffs across sessions. Read only the latest log file when resuming work; never load older logs unless investigating a specific past decision.

## Naming convention

Use three-digit sequence numbers: `NNN-short-slug.md` (for example `001-phase-1-build-and-branding.md`).

## Entry template

```markdown
# NNN: Short Title

Date: YYYY-MM-DD
Phase: Phase X (Complete / Partial)

## Summary
- Concrete outcomes and deviations from the phase plan, if any.

## Files changed
- Exact relative paths created, modified, or deleted.

## Verification
- Exact commands run and observed results (counts, exit codes, measurements).

## Next handoff
- Next phase plan to read and immediate first action.
```
