# 0004. The RaoResult core holds only the activated remedial actions

|             |                                                                                                                                                                                                                                                                                         |
|-------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Status**  | Accepted                                                                                                                                                                                                                                                                                |
| **Date**    | 2026-11-16                                                                                                                                                                                                                                                                              |
| **Domain**  | api                                                                                                                                                                                                                                                                                     |
| **Related** | PR [#1720](https://github.com/powsybl/powsybl-open-rao/pull/1720), issue [#1721](https://github.com/powsybl/powsybl-open-rao/issues/1721), issues [#2015](https://github.com/powsybl/powsybl-open-rao/issues/2015) and [#2016](https://github.com/powsybl/powsybl-open-rao/issues/2016) |

## Context

The `RaoResult` interface mixed two kinds of data: the activated remedial actions, which only the optimization produces,
and derived values (computation status, costs, flows, angles, voltages) that can be recomputed from the activated
actions and the network. Issue #1721 set the target: the result should contain only the data that stems from the
optimization, and everything recomputable should move to extensions.

## Decision

Since 7.6.0, and version 2.0 of the RAO result JSON format, the `RaoResult` core holds only the remedial action
activations per state: network actions, standard range actions, PST range actions, and the pre/post tap and set-point
values. Everything else is an optional extension of the result, in `com.powsybl.openrao.data.raoresult.api.extension`:
`Metadata` (global and per-state computation status, execution details), `CostResult`, `FlowResult`, `AngleResult`,
`VoltageResult`, `CriticalCnecsResult` (FastRAO only) and `PreTimeCouplingOverloadedCnecs` (Marmot only). Each engine
attaches the extensions it can actually fill in, and `getExtension` returns `null` when an extension is absent.

The former `RaoResult` getters are deprecated since 7.6.0: they delegate to the corresponding extension and throw an
`OpenRaoException` when it is missing. `Metadata` is immutable, and `MetadataBuilder.withExecutionDetails` replaced the
former setter. In the JSON format, the activations are gathered in a `remedialActionActivations` array replacing
`networkActionResults` and `rangeActionResults`, and the extensions are serialized under an `extensions` object.
Per-extension `isSecure` methods were dropped in review: the core `RaoResult.isSecure` methods stay the single
definition.

## Consequences

- Positive:
    - the result model is lighter and modular: a result carries only what its producing engine computed, and consumers
      read exactly the extensions they need;
    - the deprecated getters keep existing callers working during the transition, and their signatures are unchanged on
      the extensions.
- Negative / risks:
    - an extension a consumer expects can be absent, so every read must null-check `getExtension` first;
    - a deprecated getter throws when its extension is missing, a hard failure for callers that used to read, say, flows
      from a result that never attached a `FlowResult`;
    - `Metadata` immutability means the execution details can only be set at build time.
- Impact:
    - consumers migrate to the extensions (method-by-method mapping in the PR migration guide);
    - the deprecated getters are scheduled for removal in a future release;
    - the remaining tracked cases of divergent `isSecure` definitions live in issues #2015 and #2016.
