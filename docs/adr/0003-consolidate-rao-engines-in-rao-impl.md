# 0003. All RAO engines live in the rao-impl module

|             |                                                                             |
|-------------|-----------------------------------------------------------------------------|
| **Status**  | Accepted                                                                    |
| **Date**    | 2026-11-17                                                                  |
| **Domain**  | archi                                                                       |
| **Related** | PR [#2028](https://github.com/powsybl/powsybl-open-rao/pull/2028), ADR 0002 |

## Context

The three RAO engines (CASTOR, FastRAO, MARMOT) all lived in the `search-tree-rao` Maven module, 159 main classes spread
across its packages. Two problems came with that layout. Re-using a piece of one engine in another was a hassle, because
there was no module that said "this is the OpenRAO implementation". And the module's public surface exposed engine entry
points (`CastorFullOptimization`'s constructor and `run()`, `FastRao.run()`, `Marmot.run()`) that callers outside the
engines used as a public API, even though the engines were meant to be reached through the `OpenRao` provider (ADR
0002).

## Decision

All engine code moved to a new module, `open-rao-rao-impl` (`ra-optimisation/rao-impl`, package
`com.powsybl.openrao.raoimpl`): the algorithms, linear optimization, search tree, results, network pool and reports.
Inside it, `FastRao` and `Marmot` are package-private engine classes of `raoimpl.algorithms`, not providers; the only
provider is `OpenRao`.

The `search-tree-rao` module remains as a thin compatibility layer: `Castor` (registry name "SearchTreeRao"), `FastRao`
and `Marmot` (registry name "TimeCoupledRao") are `@Deprecated(since = "7.6.0")` facades delegating to `OpenRao` (the
Castor facade strips a `FastRaoParameters` extension before delegating, so it keeps its historical behavior), and
`DeprecatedProvidersTest` keeps the historical names resolvable. The engine entry points are no longer public, and the
public utilities `FastRao.copyCrac` and `FastRao.removeFlowCnecsFromCrac` have no public replacement.

## Consequences

- Positive:
    - the module boundary now matches the API boundary: `rao-impl` is the implementation, `rao-api` is the contract;
    - the engines can share code and be refactored without touching a public surface.
- Negative / risks:
    - the move renamed the packages of 159 classes (`searchtreerao.*` to `raoimpl.*`, mapping table in the PR migration
      guide) and broke every caller that imported engine classes directly or relied on `FastRao.copyCrac` /
      `FastRao.removeFlowCnecsFromCrac`;
    - CASTOR data-initialisation failures now propagate as an `OpenRaoException` instead of returning an empty
      `RaoResult`. FastRAO and Marmot already propagated their failures, so Castor swallowing them silently without
      informing the user made no sense, and raising an exception is the standard behavior. Callers that relied on the
      silent failure are affected.
- Impact:
    - callers move to the `open-rao-rao-impl` artifact and to the `OpenRao` provider;
    - the provider facades and the `TimeCoupledRao` entry point are scheduled for removal at the next release, after
      which the historical registry names disappear;
    - `monitoring` and `tests` now depend on `open-rao-rao-impl` instead of `open-rao-search-tree-rao`.
