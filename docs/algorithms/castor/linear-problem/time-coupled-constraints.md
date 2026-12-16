# Time-coupled constraints

```{toctree}
:hidden:
time-coupled-constraints/generator-constraints-filler.md
time-coupled-constraints/curative-range-actions-synchronization-filler.md
time-coupled-constraints/pst-constraints-filler.md
```

Remedial actions can be integrated in costly computations by configuring their activation cost
and variation cost.

## Redispatching remedial actions

They are defined as [injection range actions](../../../input-data/crac/json.md#injection-range-action). A redispatching remedial action is defined
on network elements representing generators. The total
redispatching activation must preserve the balance of the network so the sum of power variations of all generators and
loads implicated must be null, see [here](core-problem-filler.md#span-stylecolor-marooncostly-onlyspan---injection-balance-constraint)

Redispatching remedial actions time-coupled constraints require specific data. They can be defined with [ICS data](../../../input-data/specific-input-data/ics.md) or with a [time-coupled constraints json](../../../input-data/specific-input-data/time-coupled-constraints.md).
