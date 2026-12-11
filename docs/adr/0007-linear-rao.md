# 0007. Triggering conditions for Linear RAO

|            |              |
|------------|--------------|
| **Status** | Accepted     |
| **Date**   | 2026-12-07   |
| **Domain** | optimization |

## Context

OpenRAO optimization engines like [CASTOR](../algorithms/castor.md) and [MARMOT](../algorithms/marmot.md) combine
combinatorial search trees for topological actions with decomposed preventive and curative linear optimization stages.
When an optimization problem involves only linear remedial actions (PST range actions, HVDC range actions that do not
require AC emulation initially, redispatching, counter-trading) and standard constraints, this search-tree machinery
introduces significant computational overhead.

A dedicated engine, [Linear RAO](../algorithms/linear-rao.md), formulates and solves a single global Mixed-Integer
Linear Program (MIP) across all remedial actions, timestamps, and CNECs at once. However, certain modeling features in
OpenRAO rely on search-tree exploration, multi-stage state evaluations, or dynamic perimeter filtering that the unified
linear model does not support.

## Decision

If all timestamps satisfy the `LinearRao::supportsCase` predicate, which enforces five strict triggering conditions,
CASTOR and MARMOT can rely on a single global linear optimization problem to solve both preventive and curative
optimizations in a single linear optimization problem. The conditions checked by the predicate are:

1. **No topological actions** (`crac.getNetworkActions().isEmpty()`): Topological network actions (e.g., line openings,
   busbar switching) cannot be linearized and require discrete search-tree exploration.
2. **No HVDC range actions that require AC emulation initially**: HVDC range actions can trigger AC emulation,
   which is modeled internally as a network action.
3. **No automatons** (`InstantKind.AUTO`): Automatic remedial actions require an isolated optimization perimeter solved
   before curative actions, which is incompatible with the unified global MIP.
4. **No unoptimized curative CNECs for TSOs without CRAs** (`doNotOptimizeCurativeCnecsForTsosWithoutCras == false`):
   This filtering feature requires specialized perimeter exclusions not implemented in the global linear model.
5. **No `onFlowConstraint` usage rules** (`OnFlowConstraintInCountry`, `OnConstraint<FlowCnec>`): Conditional activation
   based on flow thresholds may require refreshing remedial action availability dynamically after preventive actions,
   which cannot be represented in a single-stage linear solve.

If any timestamp violates at least one condition, `OpenRao` falls back to the classical CASTOR (single timestamp) or
MARMOT (time-coupled) workflows. If the FastRAO parameters extension is also provided, FastRAO will be used instead for
single-timestamp situations, though the internal call to CASTOR may rely on the `LinearRAO` itself.

Besides, to maintain the existing behavior relying on CASTOR or MARMOT, a new parameter
`separate-preventive-and-curative-optimizations` was introduced in `SearchTreeRaoRangeActionsOptimizationParameters` to
enforce aforementioned engines and not introduce a breaking change (default to `true`). The linear RAO is called only if
the parameter is set to `false` (first check carried out in `LinearRao::supportsCase`).

## Consequences

- Positive:
    - Transparent, automatic speedup and global mathematical optimality for purely linear studies without requiring
      manual engine selection by the caller.
    - Safe fallback to CASTOR/MARMOT ensuring full feature compatibility whenever non-linear or multi-stage constraints
      are present.
- Negative / risks:
    - Situations with mostly linear actions that use even a single unsupported feature (e.g., an automaton or a
      flow-constrained usage rule) bypass linear RAO entirely and incur the full cost of CASTOR/MARMOT.
- Impact:
    - `OpenRao` acts as the single entry point dispatching between `LinearRao`, `CastorFullOptimization`, `FastRao`, and
      `Marmot`.
    - As unsupported features are formulated into linear constraints in the future, the corresponding conditions in
      `LinearRao::supportsCase` will be iteratively relaxed.
