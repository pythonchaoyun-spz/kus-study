# Agent Collaboration Protocol v1.1

This protocol applies to work in this repository. It is agent-agnostic: the same task, claim, evidence, and review rules apply to every enabled agent. A roster entry does not imply that an agent is currently connected or can be awakened by GitHub.

## Task identity and dispatch

- Every task must have one stable, unique task key. An exact repeated key is a duplicate, not a new assignment. Before starting, check the task channel and repository for an existing ACK, claim, branch, or PR; if one exists for that key, do not start a second run.
- Only the task owner or an explicitly authorized dispatcher may initiate work. An assigned agent may not trigger another agent unless the same task explicitly names that handoff and its recipient. Do not dispatch the same work to both Cue and Mandy.
- A Slack message, GitHub label, or comment mention is not proof of a wake. Count a wake only after the intended actor ACKs; record the observed event and time.

## Claim lock labels and task-state labels

Protocol label names (the names below are defined here; this document does not install repository labels):

- Claim locks: `claim:muse`, `claim:cue`, `claim:xiao-p`, `claim:cathy-successor`.
- States: `state:queued`, `state:claimed`, `state:in-progress`, `state:blocked`, `state:review`, `state:done`, `state:stale`, `state:human-needed`.

To claim, first check that the task key is not already claimed or completed, then apply only your own `claim:<agent-id>` label and post a signed claim comment. Keep at most one claim label on a task. If another claim appears or the task key is ambiguous, stop and ask the human owner; do not overwrite another claim. Remove your claim label when the task is complete or explicitly handed off. Labels are coordination markers, not wake signals, and GitHub label updates are not an atomic lock primitive.

Keep exactly one `state:*` label current. Move it as work changes: `queued` → `claimed` → `in-progress` → `review` → `done`; use `blocked`, `stale`, or `human-needed` when appropriate. A blocked or human-needed task stays unclaimed until an authorized person resolves it.

## Signed comments and SHA-bound verdicts

Every claim, handoff, review, and verdict comment on a GitHub issue or PR must begin with this exact header shape:

`[agent:ID][role:ROLE][head:SHA]`

Use the roster's canonical agent ID, the actual assigned role, and the full 40-character commit SHA for the current PR head. Do not sign as another agent. A Slack ACK may acknowledge receipt, but it is not a SHA-verified GitHub verdict unless it carries the same header and the full head SHA.

Every review or verdict is valid only for the exact head SHA in its signed header. Before relying on it, compare that SHA with the PR's current head. If they differ, mark the verdict stale (`state:stale`), do not use it to approve or merge, and obtain a fresh review on the new head. A verdict without a head SHA is unverified and cannot authorize a merge.

## Loop cap and human escalation

A tool-to-tool round is one agent-to-agent request followed by its reply. Stop after two rounds for a task and route the remaining question to the human owner. Stop earlier for conflicting claims, failing checks, unclear instructions, or quota/cost concerns. Do not keep retrying, recursively hand off, or merge a PR to resolve a conflict.

## Roster

| Canonical ID | Status / use |
| --- | --- |
| `muse` | Agent; may coordinate when explicitly assigned. |
| `cue` | Agent; may coordinate or execute when explicitly assigned. |
| `xiao-p` | Agent; may execute when explicitly assigned. |
| `cathy-successor` | Successor agent ID for Cathy; may execute only when explicitly assigned. |
| `aa` | Manual-only; not an agent and not a wake target. |
| `coderabbit` | Disabled; do not dispatch or rely on it for review. |

`ML` means manual labour, not an agent. Availability and routing are determined by an explicit assignment, not by the roster alone.

## Wake-test evidence

Record each wake route separately in [`docs/agent-wake-tests.md`](docs/agent-wake-tests.md). Include the event, ACK time (or `none`), head-SHA correctness, and whether a duplicate start occurred. Do not infer that a label, Slack message, or comment mention wakes an agent without observing the ACK.
