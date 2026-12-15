# 0002. A single OpenRAO provider dispatches to the engines

|             |                                                                                                                                                     |
|-------------|-----------------------------------------------------------------------------------------------------------------------------------------------------|
| **Status**  | Accepted                                                                                                                                            |
| **Date**    | 2026-11-10                                                                                                                                          |
| **Domain**  | api                                                                                                                                                 |
| **Related** | PR [#2010](https://github.com/powsybl/powsybl-open-rao/pull/2010), issue [#2007](https://github.com/powsybl/powsybl-open-rao/issues/2007), ADR 0003 |

## Context

Until 7.6.0, the `search-tree-rao` module exposed three providers: `Castor` (registry name "SearchTreeRao") and
`FastRao` (registry name "FastRao") implementing `RaoProvider`, and `Marmot` (registry name "TimeCoupledRao")
implementing a separate `TimeCoupledRaoProvider`, reached through a separate `TimeCoupledRao` entry point.

That split did not match the reality of the algorithms. Marmot and Castor genuinely answer different needs
(time-coupled runs versus single-timestamp runs), but exposing them as peers created two parallel APIs, `Rao` and
`TimeCoupledRao`, where one was enough. FastRAO, on the other hand, is not a different kind of algorithm: under the
hood it is a loop around Castor's search tree, run on a filtered sub-problem, yet it carried the same top-level status
as Castor. Choosing an engine meant choosing a registry name and an API, and the engines called each other through the
provider registry: the FastRAO inner loop ran `Rao.find("SearchTreeRao")`, and Marmot's per-timestamp pre-steps ran
`Rao.find("FastRao")`, which made the dispatch implicit and hard to test.

The alternatives were keeping the three providers and documenting which one to use, or exposing a single entry point
that picks the engine from the input and the parameters.

## Decision

There is a single RAO provider, the `OpenRao` class registered under the name "OpenRAO". It is a meta-algorithm
dispatching on the input and the parameters: a `TimeCoupledRaoInput` runs `Marmot`; a single-timestamp `RaoInput` with
more than one curative instant runs `CastorFullOptimization`; one carrying a `FastRaoParameters` extension in
`RaoParameters` runs `FastRao`; anything else runs `CastorFullOptimization`. The selection is reported through
`OpenRaoReports`.

`RaoProvider` gained the time-coupled `run` method as a default method, so existing external implementers keep
compiling. `Rao.find()` now returns the OpenRAO provider, and the `TimeCoupledRao` and `TimeCoupledRaoProvider` entry
points are deprecated since 7.6.0. The historical registry names "SearchTreeRao", "FastRao" and "TimeCoupledRao" keep
resolving (the deprecated facades that carry this are recorded in ADR 0003), so `rao.default` platform settings keep
working.

## Consequences

- Positive:
    - one entry point for every situation, single-timestamp and time-coupled; a new engine or mode becomes a dispatch
      rule, not a new provider to register;
    - the engine-to-engine calls bypass the provider registry, so the internal dispatch is explicit and unit-testable.
- Negative / risks:
    - the dispatch silently changes the behavior of two existing configurations: "SearchTreeRao" with a
      `FastRaoParameters` extension now runs FastRAO instead of the search tree, and "FastRao" without the extension now
      runs Castor instead of falling back to the default FastRAO parameters. Both are documented in the migration guide.
- Impact:
    - callers should move to `Rao.find("OpenRAO")`; time-coupled runs go through
      `Rao.find("OpenRAO").run(timeCoupledRaoInput, parameters)`, the `Rao.Runner` accepting a `TimeCoupledRaoInput`
      directly;
    - callers of `TimeCoupledRao.find(null)` who relied on the null name resolving to Marmot (the only time-coupled
      implementation at the time) must now select OpenRAO explicitly;
    - the facades are scheduled for removal at the next release (ADR 0003).

The dispatch is shared by all three engines and covers both the mono-temporal and the time-coupled entry points, for AC
and DC networks alike.
