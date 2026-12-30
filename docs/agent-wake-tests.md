# Agent wake-test record

This log records observations for the collaboration protocol in [`AGENTS.md`](../AGENTS.md). A route is counted as a wake only when the intended actor ACKs. Repository workflow inspection found active build, unit-test, and emulator-QA workflows, with no `issues:labeled`, `pull_request:labeled`, `issue_comment`, or review-comment event listener.

| Test | Event / observation | ACK time | Head-SHA correctness | Duplicate start |
| --- | --- | --- | --- | --- |
| Label-only | **Pending live PR check.** Workflow inspection found no label-event listener. The result will be updated after the label-only check on this PR. | Pending | Pending | Pending |
| Slack | Task key `KUS-PROTOCOL-2026-12-30-01` appeared in the task channel at 2026-12-30 16:55:11 +08. One matching `Cue / ACK` was observed at 16:55:48 +08 (37 seconds later). The ACK contained no head SHA; the initial repository head captured for this task was `6a5b5727df9a952a35bdf37328f39522127e3d22`. | 16:55:48 +08 | **Unverifiable:** the ACK did not include a SHA. | No second start observed for this task key. |
| Comment-mention | Not run: the repo has no issue/comment wake listener, and the roster provides no GitHub handles for an agent mention. No mention was sent. | None | N/A; no comment or ACK to verify. | No start observed. |
| Stale-SHA | Pending a manual comparison against the final PR head; no external verdict will be fabricated. | Pending | Pending | Pending |
| Duplicate-key | The existing ACK for `KUS-PROTOCOL-2026-12-30-01` was found before work; the duplicate trigger was not replayed. One matching ACK and no second start were observed. | 16:55:48 +08 | **Unverifiable:** the ACK did not include a SHA. | No duplicate start observed; duplicate dispatch suppressed by the existing-ACK check. |

The label-only and stale-SHA rows will be replaced with the final observations before this PR is complete. A missing ACK is recorded as no observed wake, not as evidence that another system could never wake an agent.
