# 0006. RAO interruption through RaoStopCondition

|             |            |
|-------------|------------|
| **Status**  | Accepted   |
| **Date**    | 2026-12-02 |
| **Domain**  | api        |

## Context

RAO computations can be computationally intensive and lengthy. Callers need mechanisms to monitor, control, and interrupt ongoing optimizations—whether due to strict operational deadlines, timeouts, or interactive user cancellation requests.

Previously, `targetEndInstant` parameters were passed to `run` methods to handle time-limited executions, but this tied the interruption mechanism directly to system clock deadlines and lacked flexibility for asynchronous stopping or user-defined stopping criteria.

## Decision

The [RAO interruption mechanism](../algorithms/rao-stop-condition.md) is structured around a decoupled caller-provider architecture:

- **`RaoStopCondition` & `RaoInterruptionKind`**: A public functional interface `RaoStopCondition` allows callers to provide the requested `RaoInterruptionKind` (`DO_NOT_STOP`, `AS_SOON_AS_RESULTS_AVAILABLE`, `AS_SOON_AS_POSSIBLE`). The user is free to update the stop condition status (for example, asynchronously via `AtomicRaoStopCondition`) and implement their own custom stopping conditions, while it is the provider's responsibility to determine whether a usable intermediate result has been reached or not.
- **`RaoInterrupter`**: An internal engine utility responsible for evaluating the condition at key optimization checkpoints (sensitivity analyses, search-tree iterations, linear problem solves) and reporting/logging events before throwing exceptions.
- **`RaoInterruptedException`**: A runtime exception thrown by `RaoInterrupter` to safely interrupt the execution flow, carry intermediate optimization results, and allow `OpenRao` to return valid partial results or an empty result gracefully.
- **Result Metadata & TerminationReason**: Early interruption is recorded in the `RaoResult` `Metadata` extension through execution details (indicating which optimization step was interrupted) and a dedicated `terminationReason` field typed by the new `TerminationReason` enum:
    - `TerminationReason.FINISHED` when the RAO completed normally;
    - `TerminationReason.INTERRUPTED_WITH_RESULTS` when the RAO was stopped after producing usable intermediate results;
    - `TerminationReason.INTERRUPTED_WITHOUT_RESULTS` when the RAO was aborted before any results were computed.
- **Deprecation of `targetEndInstant`**: Using `targetEndInstant` in the `run` methods has been deprecated since it is redundant with stop conditions, though the behavior may differ slightly, and OpenRAO will neither provide nor maintain such a time-based stop condition implementation.

## Consequences

- Positive:
    - Users are free to choose the stop condition that suits them the most (custom deadlines, reactive signals, external event listeners) and can still force the RAO to stop at any time using `AS_SOON_AS_POSSIBLE`.
    - Clean separation of concerns between interruption signaling (caller) and result validity management (provider).
    - Consistent and standardized reporting and error propagation across algorithms.
- Negative / risks:
    - For FastRAO and MARMOT, the interruption works only after the first iteration.
    - Custom `RaoStopCondition` implementations must be non-blocking and must not throw exceptions; any uncaught exception causes an abnormal termination via `OpenRaoException`.
- Impact:
    - RAO runners and optimization algorithms pass `RaoInterrupter` to subroutines to check for interruption.
    - `targetEndInstant` in `run` signatures is deprecated in favor of `RaoStopCondition`.
