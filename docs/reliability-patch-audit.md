# Reliability patch audit — Learning / SSM transport

Branch reviewed: `subidash-light-upgrade`
Review point: `dc063f9` (working tree was already dirty; no source changes made by this audit).

The seven changes below are an explicitly selected **Learning/SSM reliability tranche** in the branch history, not unapplied patch files. The repository has no tag, manifest, branch marker or patch-series metadata identifying a canonical “seven prepared patches” set. A second plausible historical grouping replaces the OpenPort compatibility and dashboard-hold follow-ups with `c115464` (RomRaider XML merge semantics) and `df0d583` (OpenPort ISO-TP deadline test). The exact original grouping therefore remains unverified. The tranche below was selected because its seven commits form the most direct Learning cancellation → refusal → session-owned recovery → typed transport → exchange compatibility → dashboard continuity chain. They were reviewed in place; none was cherry-picked or reapplied.

## Seven commits reviewed

| Order | Commit | Scope | Audit result |
|---:|---|---|---|
| 1 | `4778f0d5da44219d4e5ed173314a50dbf1a91cce` | Propagate cancellation through Learning reads, SSM reads and block reads; ensure cancellation is not converted into a normal Learning error. | Core propagation is present and covered by unit tests. Cancellation remains cooperative around synchronous transport calls; an in-flight blocking exchange cannot be interrupted until the transport returns. |
| 2 | `4da9dfe5f23e6cd7cbbc466a31117d715328422e` | Preserve explicit CAN ECU NRC refusals and avoid treating a refusal as a request-size miss eligible for splitting/retry. | Correct distinction is implemented for transport-level refusals. The later Learning-level spare-bank classification has a separate bug noted below. |
| 3 | `ac9e7d6b7c574f50c751f731fb7fc7884dc07199` | Queue recovery requests and let the owning ECU session perform a temporary K-Line Learning read, verify ECU identity, then restore CAN. | Ownership and identity checks are present. Important lifecycle/race cases are not directly covered by tests (see follow-ups). |
| 4 | `549230bdb1e00088be58dff40bad73794c9b031d` | Forward cancellation through the public/context Learning read path. | Cancellation callback is forwarded; no independent issue found in this small follow-up. |
| 5 | `493e2a54f939d444bf28f1c7aed4ef4c390c1def` | Introduce typed transport outcomes: reply, no response, refusal, malformed data, pending, adapter/transport failure. | Typed outcomes and narrow retry policy are implemented with fake-transport tests. Physical adapters were not exercised in this audit. |
| 6 | `e931661b570fc1061a4e67d0c995be6e1f1b1b7e` | Preserve OpenPort and ELM exchange behavior while adding outcome classification, response deadlines and recovery handling. | The current unit suite covers protocol/parser/deadline paths; this is not a substitute for a live OpenPort/ELM session. |
| 7 | `9441dad9cdec2c806e9e4d034577fecb4428e397` | Preserve dashboard values during the temporary Learning K-Line detour. | Hold behavior exists, but its fixed 12-second window may be shorter than slow K-Line open + Learning read + CAN restore. This is a timing risk, not a reproduced failure. |

## Findings requiring follow-up

### High priority — CAN refusal can be hidden after the optional second bank

In the current working tree, `app/src/main/java/com/o2z/subidash/light/ssm/LearnedValues.kt:363-368,385-386,436-452`, `spareAsk` is set when reading the optional E62–E65 bank but is not reset before required axis reads. `noteResult()` suppresses NRC `0x12` while `spareAsk` is true. If the optional bank is followed by a required AF/RPM/load axis refusal, `canRefused` can remain false and the Learning UI may not request the session-owned K-Line retry.

The current tests cover an optional second-bank-only refusal and a first-bank refusal, but not the critical ordering: optional E62–E65 read followed by a required axis NRC `0x12`. Add that regression before relying on the CAN→K-Line recovery path. This finding applies to the current dirty working tree, not necessarily to the historical state of each of the seven commits.

### Recovery lifecycle coverage gaps

There are no direct tests for:

- queue creation, consumption and cleanup across a session lifecycle;
- cancellation while the temporary K-Line detour is opening or reading;
- the 30-second recovery waiter timeout;
- failure to reopen CAN or restoration to a different ECU identity;
- completion/cancellation of pending requests when the owning session shuts down.

`EcuSessionBusTest` verifies bus selection, but does not exercise the recovery state machine. These tests should be added around a fake session/transport owner before calling the recovery path fully covered.

### Dashboard hold timing

The dashboard hold is fixed at 12 seconds and starts before K-Line open/read/CAN restore; the Learning read budget is 8 seconds. Slow adapter setup or session restoration can exceed the hold and allow link-loss handling to clear the displayed values. Add a delayed-session test and prefer a hold tied to the detour lifecycle rather than a guessed fixed duration if the test demonstrates the race.

### Physical transport validation remains separate

The typed SSM/ISO-TP/OpenPort/ELM tests use fakes and cover classification, pending responses, deadlines, retirement and cancellation. They do not establish behavior with a physical OpenPort or ELM adapter. Keep hardware validation as a separate release gate.

## Validation at review point

- `:app:testDebugUnitTest --rerun-tasks`: **1,448 tests, 0 failures, 0 errors, 0 skipped**.
- `git diff --check`: passed.
- No application source files were edited by this audit.
- No commit, checkout, reset, clean, push or hardware operation was performed.

The full test run validates the current working tree as a whole, including pre-existing user changes. It does not prove the untested race scenarios above or physical adapter behavior.
