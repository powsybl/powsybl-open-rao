# Modeling the PST tap gradient constraints

## Hypotheses

The constraints apply to a preventive PST range action that is available at both timestamps of a consecutive pair. No
constraint is created for a pair if the range action is missing at either timestamp. The PST model must be set to
`APPROXIMATED_INTEGERS` or `HYBRID` in the [PST model parameter](../../../../parameters/implementation-specific-parameters.md#pst-model).
For more details about the tap-position variable, see [Using integer variables for PST taps](../discrete-pst-tap-filler.md).

## Parameters and input data

### Sets

| Name                                      | Symbol                | Details |
|-------------------------------------------|-----------------------|---------|
| PSTs with time-coupled constraints        | $\Pi$                 | Set of PSTs identified by their IDs in the time-coupled constraints. |
| Timestamps                                | $\mathcal{T}$         | Set of timestamps on which the optimization is performed. |
| Consecutive timestamp pairs               | $\mathcal{T}_{N-1}$   | Set of all timestamps except the last one. |

### Parameters

| Name                  | Symbol             | Details |
|-----------------------|--------------------|---------|
| Time gap              | $\Delta_{\tau}$    | Duration in hours between consecutive timestamps; assumed constant. |
| Upward tap gradient   | $\nabla^{+}(p)$    | Maximum upward tap variation per hour for PST $p$. Optional and non-negative. |
| Downward tap gradient | $\nabla^{-}(p)$    | Maximum downward tap variation per hour for PST $p$. Optional and non-positive. |

For input fields and an example, see the [PST constraints input-data documentation](../../../../input-data/specific-input-data/time-coupled-constraints.md#pst-constraints).

## Optimization variables

### Used optimization variables

| Name                   | Symbol     | Defined in                                                                    |
|------------------------|------------|-------------------------------------------------------------------------------|
| PST tap position | $\tau(r,s_t,t)$  | [DiscretePstTapProblemFiller](../discrete-pst-tap-filler.md#defined-optimization-variables) |
| PST range actionset-point | $A(r,s,t)$ | [CoreProblemFiller](../core-problem-filler.md#defined-optimization-variables) |


## Constraints

### C1 - Tap gradient constraints

For each PST $p \in \Pi$ and each consecutive timestamp pair $(t,t+\Delta_{\tau})$, if PST range action $r$ belongs to
$p$ and is optimized at both timestamps, its tap variation is bounded by the configured gradients.  If a
gradient is not specified, its corresponding bound is unbounded: $-\infty$ for the downward bound or $+\infty$ for the
upward bound.

In **APPROXIMATED_INTEGER mode**:

$$
\nabla^{-}(p) \Delta_{\tau} \leq
\tau(r,s_{t+\Delta_{\tau}},t+\Delta_{\tau}) - \tau(r,s_t,t)
\leq \nabla^{+}(p) \Delta_{\tau}
$$

Where $s_t$ and $s_{t+\Delta_{\tau}}$ are the preventive states at the corresponding timestamps.

In **HYBRID mode**, a first solver iteration uses this angle-based approximation to find a good starting point quickly; then replaces it with the `APPROXIMATED_INTEGERS` constraint above, which enforces the limit exactly during a second solve.


$$
\nabla^{-}(p) \Delta_{\tau} \leq c_{angle->tap}(r) * (A(r,s_{t+\Delta_{\tau}},t+\Delta_{\tau}) - A(r,s_t,t))
\leq \nabla^{+}(p) \Delta_{\tau}
$$

$$c_{angle->tap}(r) = \frac{t_{max}(r) - t_{min}(r)}{\theta_{max}(r) - \theta_{min}(r)}$$


Here, $t_{min}(r)$ and $t_{max}(r)$ are the minimum and maximum tap positions of the pst r, and $\theta_{min}(r)$ and
$\theta_{max}(r)$ are the corresponding minimum and maximum angles.