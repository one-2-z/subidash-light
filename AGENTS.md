# Session quality, multi-agent work and automatic handoff (Codex CLI / AGENTS.md)

Follow these six rules when working with Codex CLI on free.pirten.com, from assigning tasks to running tests. For long tasks, write `HANDOFF.md` automatically when any session limit reaches 85% usage and ask the user to open a new session.

## Six rules for session quality and multi-agent work

1. **Develop and verify in the same session.** Each independent session should cover a real coding task from editing the code to running the tests. Include at least 2 user turns and at least 15 valid historical assistant messages, system instructions, tool definitions and actual calls with matching results. Keep one-off questions, single-line lookups and small tasks that need no tools in the main session. Never add turns just to reach a threshold.
2. **Give each agent a distinct assignment.** When working in parallel, assign a separate module or subtask to each session and keep the scopes distinct. Avoid sending the same problem or identical prompt to multiple sessions. Duplicate tasks earn no pass reward.
3. **Keep the full context and stay with the same model.** Turn off automatic context compaction in the client. Avoid manual compaction (`/compact`) and switching to a model outside this site midway through a session.
4. **Use a coding client.** You may redact locally before sending and hand off work to a new session. Never inflate traffic, fold history, compact context, rewrite sent tool arguments or replies, or alter encrypted reasoning. Pre-forwarding blocks receive no regular review. Incomplete recorded history may be excluded or fail review. Stop automatic handoff on the first failure to avoid repeated short sessions that lower your pass rate. Choose Codex CLI, Claude Code, OpenCode or Cline. Use `/v1/responses` if your client supports Responses. In newer versions of Codex, set `approvals_reviewer = "user"` at the top level of `~/.codex/config.toml`. This gives the user control of approvals and disables `codex-auto-review`, which is unavailable here.
5. **Protect keys, credentials and private code.** Keep real API keys, tokens, PEM private keys, sensitive personal information, code from private company repositories and confidential company or client materials out of prompts, terminal output, logs, unit tests and handoff files. Use the [isolation scripts](https://free.pirten.com/isolation?lang=en) to share only the current project directory.
6. **Hand off early and withdraw sessions carefully.** When calls, historical assistant turns or input context reach 85% of their respective limits, follow the steps below to write `HANDOFF.md` and remind the user to open a new session before reaching a limit. Withdrawing a session on the Quality page permanently deletes undelivered content without adding a failure. Previous usage still counts.

## Automatic handoff

Check the current call, assistant turn and context limits separately. Context compaction is disabled on this site. Current session limits: GPT 100 calls / GPT 100 assistant turns / Gemini 140 calls / Gemini 140 assistant turns / GPT 250K input tokens / Gemini 1M input tokens (use this gateway's limits rather than the model window shown in the client). Use the following procedure for long tasks.

1. **Track progress and watch for limits.**
   - Keep track of the total assistant turns, tool calls and context size as you work.
   - During normal development, focus on implementing, verifying and debugging the change. Do not interrupt early for a handoff while well below these warning thresholds unless the user asks to hand off, so you avoid leaving a short session.

2. **Start the handoff as soon as a threshold is reached.**
   - Calls, assistant turns or input context reach **85%** of their respective limits (GPT 85 calls / GPT 85 assistant turns / Gemini 119 calls / Gemini 119 assistant turns / GPT 212500 input tokens / Gemini 850K input tokens), or `X-Pirten-Handoff-Status` is `warn`. Switch immediately on `rotate_required`.
   - After loading long logs or large files, start the handoff once the estimated input context approaches that **85%** threshold.

3. **Write `HANDOFF.md` and stop.**
   - Finish the smallest change in progress, leaving the code in a state that builds or with a clearly identified issue. Avoid starting a large refactor near the limit.
   - Create or replace `HANDOFF.md` in the project root with these five sections.
     1. **Goal and acceptance criteria** — State the intended outcome and how to verify it in one sentence.
     2. **Completed changes** — List exact file paths, key functions or symbols, and what changed.
     3. **Checks and actual results** — Include the commands, passing checks, remaining failures and relevant excerpts from the original errors.
     4. **Remaining work and first action** — Give the next session one to three steps in order.
     5. **Constraints and lessons learned** — Record boundaries and approaches that have already failed.
   - Confirm that you saved `HANDOFF.md` and ask the user to open a new session. Write one sentence the user can paste into the new session. Name the specific subtask to tackle next, explain how to verify the result, and ask the assistant to read `HANDOFF.md` first. Fill in the details yourself.

4. **Resume in the next session.**
   - When the user asks to continue, read `HANDOFF.md` and the key files it references. Start with the first remaining action and avoid repeating completed work.
   - After all acceptance checks pass, update or clean up `HANDOFF.md` as appropriate.
