# RouteZAR Agent Routing

Use this guide to choose an agent and model when adding a task to [PLAN.md](PLAN.md). Record exactly one recommended agent and one recommended model per task before implementation. If the work needs a different model for implementation, review, polish, or follow-up analysis, give that work its own pending task ID.

## Choose the agent

| Agent | Best fit |
| --- | --- |
| Codex | Implementation, Kotlin and Compose wiring, persistence, WorkManager, tests, and documentation changes. |
| Claude Code | Product decisions, architecture, data model design, and task decomposition, especially when decisions are expensive to reverse. |
| Gemini / Antigravity | UI polish, visual hierarchy, spacing, and copy once behavior is specified. |
| Gemini in Android Studio | Gradle diagnostics, Compose previews, IDE inspections, and localized Kotlin or UI changes. |

Assign primary decisions about persistence, balance, deductions, and architecture to Codex or Claude Code. Gemini can implement a design already specified in the plan when the task explicitly assigns that scope.

## Choose the model

These are the RouteZAR model tiers as of December 16, 2026. Choose the best-fit normal model first and record the reason for any premium assignment in its task.

| Mode | Claude Code | Codex / ChatGPT Work | When to use it |
| --- | --- | --- | --- |
| Normal | Claude Sonnet 5.5 | GPT-6.1 Terra | Routine planning, implementation, docs, tests, bug fixes, localized Compose work, and straightforward DataStore changes. |
| Premium | Claude Opus 5.5 | GPT-6.2 Sol | Work whose risk, complexity, or cost of reversal warrants extra spend, such as balance-affecting migrations, deduction-history redesign, complex WorkManager behavior, or independent review of high-risk changes. |

Model references for the tiers above. [Claude Sonnet](https://www.anthropic.com/claude/sonnet) · [Claude Opus](https://www.anthropic.com/claude/opus) · [OpenAI model catalog](https://developers.openai.com/api/docs/models)

OpenAI model availability depends on the plan and workspace. Check the picker when planning a task. If Terra is unavailable, prefer Sonnet for normal work where Claude Code fits. [ChatGPT Work and Codex availability](https://help.openai.com/en/articles/20001275-chatgpt-work-and-codex)

### Rare premium exception for Astra

Use **GPT-6.3 Astra** only when Opus or Sol cannot reasonably resolve a specific high-impact problem. Record the unresolved question and why the usual premium choices are insufficient in a separate, narrowly scoped task. Keep routine implementation, tests, and review on their usual tiers. At standard API rates, Astra costs four times as much as Sol per input or output token. [OpenAI model catalog and pricing](https://developers.openai.com/api/docs/models)

## When to split a task

- The change can create incorrect balance state.
- The change introduces or migrates persisted data.
- The change alters automatic deduction timing, idempotency, skip, or revert behavior.
- The work spans multiple screens and storage.
- The first implementation attempt hits a test failure whose cause is unclear.
- The decision is hard to reverse after user data exists.
