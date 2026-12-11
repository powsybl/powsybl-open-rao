# Linear RAO

**LinearRAO** is a lightweight optimization engine in PowSyBl OpenRAO dedicated to optimizing purely linear
remedial actions without exploring topological combinations. Currently, only three types of remedial actions are
considered purely linear: [PST range actions](../input-data/crac/json.md#pst-range-action),
[injection range actions / redispatching](../input-data/crac/json.md#injection-range-action) and
[HVDC range actions](../input-data/crac/json.md#hvdc-range-action) that do not initally rely on AC emulation.

## General presentation

While [CASTOR](castor.md) algorithm combines a search-tree to explore topological (discrete) remedial actions with
linear optimization of continuous and discrete range actions, simpler situations may only rely on linear remedial
actions which means that the whole search-tree logic and the greedy sequential preventive and curative optimizations can
be ignored. Instead, a global linear model considering all remedial actions and all CNECs at once can be solved.

Linear RAO seamlessly supports both single-timestamp optimization and multi-timestamp (time-coupled) optimization.

## Linear model

All the linear equations used in the LinearRAO are the same used in CASTOR and MARMOT and are detailed in
[this dedicated section](./castor/linear-problem.md).

## Triggering conditions

When running OpenRAO via the standard `OpenRao` provider, the input data is analyzed to detect whether a situation
can be handled exclusively by Linear RAO. In a multi-timestamp (time-coupled) context, all timestamps must satisfy
these conditions for Linear RAO to be triggered:

1. **No topological actions (network actions)**:
   The CRAC must contain no network actions (`crac.getNetworkActions().isEmpty()`). Network actions represent discrete
   grid topology modifications (line openings, busbar switching) that cannot be linearized and require search-tree
   exploration.

2. **No HVDC range actions initially relying on AC emulation**:
   The CRAC must contain no HVDC range actions (`crac.getHvdcRangeActions().isEmpty()`) that initially rely on AC
   emulation. These HVDC range actions can trigger AC emulation, which is modeled as a network action.

3. **No automatons (automatic remedial actions)**:
   The CRAC must not contain range actions associated with automatic states (`InstantKind.AUTO`). Automatons require an
   isolated optimization perimeter before curative actions are assessed, which is not supported in the unified global
   linear optimization.

4. **No unoptimized curative CNECs for TSOs without CRAs**:
   The parameter `not-optimized-cnecs.do-not-optimize-curative-cnecs-for-tsos-without-cras` must be `false`. This
   feature requires specialized perimeter filtering currently not supported in the global linear model.

5. **No `onFlowConstraint` usage rules**:
   Remedial actions must not have conditional usage rules such as `OnFlowConstraintInCountry` or `OnConstraint<FlowCnec>`.
   These usage rules evaluate conditional activation based on flow thresholds and may require refreshing remedial action
   availability dynamically between preventive and curative stages. Besides, triggering curative actions on overloads
   after PRAs as part of the same global linear model is not currently supported.

If any of these conditions is not met, OpenRAO falls back to [CASTOR](castor.md) (or 
[FastRAO](./castor/performance.md#fastrao)) for single-timestamp cases, or to [MARMOT](marmot.md) for time-coupled
multi-timestamp cases.
