# Development rules

- Prioritize a runnable, demonstrable MVP over speculative abstractions.
- Use public knowledge and independently written code only; never import employer code, documents, credentials or data.
- Keep main reviewable; use feature branches and pull requests. Do not merge or deploy commercially without owner approval.
- Record material architecture and product decisions, including assumptions and alternatives.
- Never claim tests passed unless executed successfully. Add regression tests for correctness fixes.
- Treat tenant isolation, authorization, secrets and recovery safety as mandatory.
- Never replay an external side effect solely because a local record is absent.
- Preserve journal history; use explicit corrective events and version checks.
- Keep infrastructure minimal. Introduce dependencies only when justified.
- Update PROJECT_STATUS.md after material milestones.
