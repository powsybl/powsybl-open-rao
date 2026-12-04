# Optimization of costly remedial actions

While some processes aim at generating as much margin as possible, others attempt to secure the network while spending as
little as possible on remedial actions. OpenRAO and its CASTOR implementation offer the possibility to optimize the
selection of remedial actions cost-wise.

> ⚙️ **Objective function setting**
>
> To run OpenRAO in costly mode, the [objective function type](../../../../parameters/business-parameters.md#type) must be set to
> `MIN_COST`

In costly mode, the goal of the RAO is two-fold:

1. it must secure the network (i.e. secure the base-case and all contingency scenarios). When the RAO doesn't succeed in securing the network, the objective function is [penalized](#securing-the-network-cost)
2. this must come at the [lowest monetary cost](#remedial-action-cost) possible

## Securing the network cost

In costly mode, the aim is no longer to maximize the minimum margin, but simply to make it secure. In order to prevent
the RAO from choosing set-points to make the minimum margin perfectly equal to 0, which could lead to future rounding
errors or unsecure situations using another load flow engine or configuration, one solution is to shift the security
domain of the lines by a few MW or A to keep a margin of error. This security shift is noted as $\Delta_{secure}$.

> ⚙️ The security domain shift is set with the
> [`shifted-violation-threshold`](../../../../parameters/implementation-specific-parameters.md#shifted-violation-threshold) parameter.

Thus, securing the network means ensuring that  ($MM \geq \Delta_{secure}$). 
The minimum margin violation ($MMV$)  represents the gap (MW or A) between the minimum margin and the shifted threshold 

$$MM + MMV \geq \Delta_{secure} \text{, with }  MMV \geq 0$$


$MMV$ is penalized by a penalty $P_{overload}$ in the objective function, representing the cost of not having secured the network.

Participation to the objective function: 

$$\text{Minimize } P_{overload} \times MMV$$

> ⚙️ The overload penalty is set with the
> [`shifted-violation-penalty`](../../../../parameters/implementation-specific-parameters.md#shifted-violation-penalty) parameter.


## Remedial action cost

Remedial actions have inherent costs that represent the operators' expenses. Costs can be divided in two categories:

1. **activation costs** which are only taken into account if the remedial action is chosen by the RAO;
2. **variation costs**, only defined for [range actions](../../../../input-data/crac/json.md#range-actions). They
   represent what it costs to shift an HVDC or redispatching action's set-point by 1 MW, or to pass one tap for
   PSTs. These variation costs can be different based on the variation direction (upward or downward).

Using the same notations as in the
[section dedicated to the linear problem](../core-problem-filler.md#span-stylecolor-marooncostly-onlyspan---remedial-actions-cost-optimization), the
participation of the costs of remedial actions to the objective function is the sum of the activation and
variation costs of remedial actions for all optimization states.

The cost parameters of remedial actions are defined in the CRAC, per remedial action:

| CRAC field            | Meaning                                                                                                       | Unit                            |
|-----------------------|---------------------------------------------------------------------------------------------------------------|---------------------------------|
| `activationCost`      | one-shot cost incurred when the RAO activates the remedial action                                             | monetary cost                   |
| `variationCosts.up`   | cost for each upward variation (per tap for PSTs, per MW for HVDC, redispatching and injection range actions) | monetary cost per tap or per MW |
| `variationCosts.down` | cost for each downward variation (same units as `variationCosts.up`)                                          | monetary cost per tap or per MW |

See the [CRAC JSON documentation](../../../../input-data/crac/json.md) for the field definitions.

$$\text{Minimize } \sum_{r \in \mathcal{RA}} \sum_{s \in \mathcal{S}} c(r, s)$$

$$c(r, s) = \begin{cases}
c^{act}(r) \delta(r,s) & \text{if $r$ is a network action}\\
c^{act}(r) \delta(r,s) + c_{\Delta}^{+}(r) \Delta^{+}(r,s) + c_{\Delta}^{-}(r) \Delta^{-}(r,s)
& \text{if $r$ is a range action}\\
\end{cases}$$

### PST variation costs

PST variation costs are specified per tap in `variationCosts.up` and `variationCosts.down`. 

The `APPROXIMATED_INTEGERS`
model applies these costs directly to the number of taps moved in each direction.

With the `CONTINUOUS` model, the optimizer uses angle set-points instead of tap positions. To approximate the cost in MILP the per-tap cost is converted to a cost per degree using the full tap-to-angle conversion map:

$$c_{angle}^{+/-} = c_{tap}^{+/-} \times \frac{t_{max} - t_{min}}{\theta_{max} - \theta_{min}}$$

Here, $t_{min}$ and $t_{max}$ are the minimum and maximum tap positions in the map, and $\theta_{min}$ and
$\theta_{max}$ are the corresponding minimum and maximum angles.

> Warning: This factor uses the average tap-to-angle ratio across the full range, so it approximates the cost when tap spacing is nonuniform.

The `HYBRID` model uses this angle-based cost during its continuous phase. Before discrete refinement,
the continuous PST variation costs is removed and the  per-tap costs to total upward or downward tap variation is applied.

See [PST model](../../../../parameters/implementation-specific-parameters.md#pst-model) for the model selection details
and [Using integer variables for PST taps](../discrete-pst-tap-filler.md) for discrete PST modeling.

## Objective function

$$\text{Minimize } \underbrace{\sum_{r \in \mathcal{RA}} \sum_{s \in \mathcal{S}}
c(r, s)}_{\text{Functional cost = remedial actions expenses}} + \underbrace{P_{overload}
\times MMV}_{\text{Virtual cost = penalty on minimal margin violation}}$$