# Agent wake-test record

This log records observations for the collaboration protocol in [`AGENTS.md`](../AGENTS.md). A route is counted as a wake only when the intended actor ACKs. Repository workflow inspection found active build, unit-test, and emulator-QA workflows, with no `issues:labeled`, `pull_request:labeled`, `issue_comment`, or review-comment event listener.

| Test | Event / observation | ACK time | Head-SHA correctness | Duplicate start |
| --- | --- | --- | --- | --- |
| Label-only | Applied the existing `documentation` label to PR #3 at 2026-12-30 16:59:25 +08 while its head was `9e0f142404d5ad0f5fd33d968ff38034bd8af911`. Checked the task channel at 17:00:49 +08 (84 seconds later); no post-label ACK appeared. | None during the observation window. | N/A for an ACK; the PR head at the label event was recorded above. | No second start observed during the observation window. |
| Slack | Task key `KUS-PROTOCOL-2026-12-30-01` appeared at 2026-12-30 16:55:11 +08. One matching `Cue / ACK` was observed at 16:55:48 +08 (37 seconds later). The ACK contained no head SHA; the repository baseline captured at checkout was `6a5b5727df9a952a35bdf37328f39522127e3d22`. | 16:55:48 +08 | **Unverifiable:** the ACK did not include a SHA. | No second start observed for this task key. |
| Comment-mention | Not run: the repo has no issue/comment wake listener, and the roster provides no GitHub handles for an agent mention. No mention was sent. | None | N/A; no comment or ACK to verify. | No test start; no mention was sent. |
| Stale-SHA | Manual rule check, not a live agent verdict: compared a simulated signed-verdict header at baseline `6a5b5727df9a952a35bdf37328f39522127e3d22` with PR #3 head `9e0f142404d5ad0f5fd33d968ff38034bd8af911`. The mismatch was flagged stale; no verdict was accepted. | None | **Correctly flagged stale** in the manual comparison; no ACK was issued. | No test start; no verdict was accepted. |
| Duplicate-key | Found the existing ACK for `KUS-PROTOCOL-2026-12-30-01` before work and did not replay the key. One matching ACK and no second start were observed. | 16:55:48 +08 | **Unverifiable:** the ACK did not include a SHA. | No duplicate start observed; duplicate dispatch was suppressed by the existing-ACK check. |

A missing ACK is recorded as no observed wake, not as evidence that another system could never wake an agent. The stale-SHA row is a manual comparison, not proof that an external system enforces the rule; the comment-mention row is explicitly not run.
