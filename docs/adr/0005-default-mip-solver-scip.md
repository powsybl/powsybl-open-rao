# 0005. SCIP is the default MIP solver for range actions optimization

|             |                                                                   |
|-------------|-------------------------------------------------------------------|
| **Status**  | Accepted                                                          |
| **Date**    | 2026-11-13                                                        |
| **Domain**  | algo                                                              |
| **Related** | PR [#1981](https://github.com/powsybl/powsybl-open-rao/pull/1981) |

## Context

Range actions optimization solves its linear problem through a MIP solver, selected with the `Solver` enum of
`SearchTreeRaoRangeActionsOptimizationParameters` and mapped to OR-Tools in `OpenRaoMPSolver`. The default had been CBC
since the enum was introduced; CBC, SCIP XPRESS and Gurobi are all selectable.

The default was switched to SCIP in #1981 because SCIP is a more evolved and actively maintained solver than CBC.

## Decision

`LinearOptimizationSolver.DEFAULT_SOLVER` is `Solver.SCIP`. Callers that want another solver have to set it explicitly
in `SearchTreeRaoRangeActionsOptimizationParameters`; the 119 JSON parameter files bundled in the repository were
updated to match. The switch was labeled a breaking change, because the default solver can change the numerical behavior
of every range actions optimization run that does not pin a solver.

## Consequences

- Positive:
    - the default rests on the better-maintained solver, so solver improvements and fixes reach the default
      configuration without users changing anything.
- Negative / risks:
    - results can differ from CBC on problems where the two solvers stop at different points within the MIP gap, so
      benchmarks and expected values pinned against CBC may drift.
- Impact:
    - any deployment that relied on the default now runs SCIP; only external parameter files that omit the solver field
      are affected, since every bundled file pins the solver explicitly.
