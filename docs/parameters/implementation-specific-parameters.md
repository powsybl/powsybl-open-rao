# Implementation specific parameters

## RAO parameters Extensions

The extensions are used to configure RAO implementation specific parameters.
They are configured through the `extensions` field of the [RaoParameters](business-parameters.md) file;
each extension is identified in the JSON file by the name given in backticks in its section description below.

### OpenRAO Search Tree Parameters extension

This extension (`open-rao-search-tree-parameters`) is used to configure OpenRAO specific parameters for search tree algorithms.

#### Objective function parameters

These parameters (JSON sub-object `objective-function` of the `open-rao-search-tree-parameters` extension) configure the objective function of the search tree RAO.

##### curative-min-obj-improvement
- **Expected value**: numeric value, where the unit is that of the objective function
- **Default value**: 0
- **Usage**: used as a minimum improvement of the preventive RAO objective value for the curative RAO objective value,
  when [type](business-parameters.md#type) is set to MAX_MIN_MARGIN or MAX_MIN_RELATIVE_MARGIN.

#### Range actions optimization parameters
These parameters (`range-actions-optimization`) tune the [linear optimizer](../algorithms/castor/linear-problem.md) used to optimize range actions.  
(See [Modeling CNECs and range actions](../algorithms/castor/linear-problem/core-problem-filler.md))

##### max-mip-iterations
- **Expected value**: integer
- **Default value**: 10
- **Usage**: defines the maximum number of iterations to be executed by the iterating linear optimizer of the RAO.  
  One iteration of the iterating linear optimizer includes: the resolution of one linear problem (MIP), an update of the
  network with the optimal PST taps found in the linear problem, a security analysis of the updated network and an
  assessment of the objective function based on the results of the security analysis.  
  The linear problem relies on sensitivity coefficients to estimate the flows on each CNEC, and those estimations might
  not be perfect when several PSTs taps are significantly changed. When the linear optimization problem makes a (n+1)th
  iteration, it refines its solution with new sensitivity coefficients, which better describe the neighborhood of the
  solution found in iteration (n).  
  Note that the linear optimization problems usually "converge" with very few iterations (1 to 4 iterations).

##### pst-model
- **Expected value**: one of the following:
  - "CONTINUOUS"
  - "APPROXIMATED_INTEGERS"
  - "HYBRID"
- **Default value**: "CONTINUOUS"
- **Usage**: the method to model PSTs in the linear problem:
  - **CONTINUOUS**: PSTs are represented by their angle set-points; the set-points are continuous optimization variables
    and OpenRAO rounds the result to the best tap (around the optimal set-point) after optimization. This approach is not
    very precise but does not create integer optimization variables; thus it is quicker to solve, especially with
    open-source solvers.
  - **APPROXIMATED_INTEGERS**: a PST is represented by its tap positions, and these tap positions are considered
    proportional to the PST's angle set-point (hence the "approximated" adjective). Thus, these tap positions can be
    used as a multiplier of the sensitivity values when representing the impact of the PST on CNECs. This approach is
    more precise and thus has the advantage of better respecting Loop-Flow and MNEC constraints. But it introduces
    integer variables (tap positions) and can be harder to solve.  
    See [Using integer variables for PST taps](../algorithms/castor/linear-problem/discrete-pst-tap-filler.md).
  - **HYBRID**: First optimizes continuous angle set-points, then rebuilds and resolves the problem with approximated
  integer tap positions anchored around the continuous solution. The discrete refinement is performed before checking convergence. 
  This option is incompatible with MIN_COST objective function, PST gradient constraint and maximum elementary-action limits; use **APPROXIMATED_INTEGERS** for those cases.

##### pst-sensitivity-threshold
- **Expected value**: numeric value, unit: [flow unit](business-parameters.md#objective-function-parameters) / ° (per degree)
- **Default value**: 1e-6
- **Usage**: the PST sensitivity coefficients which are below the `pst-sensitivity-threshold` will be considered equal to
  zero by the linear optimization problem. Filtering small sensitivity coefficients has the two following perks
  for the RAO:
  - it decreases the complexity of the optimization problem by reducing significantly the number of non-zero elements
  - it can avoid changes of PST set-points when they only allow earning a few MW on the margins of some CNECs.

##### hvdc-sensitivity-threshold
- **Expected value**: numeric value, unit: [flow unit](business-parameters.md#objective-function-parameters) / MW
- **Default value**: 1e-6
- **Usage**: the HVDC sensitivity coefficients which are below the `hvdc-sensitivity-threshold` will be considered equal
  to zero by the linear optimization problem. Filtering some of the small sensitivity coefficients has the two
  following perks regarding the RAO:
  - it decreases the complexity of the optimization problem by reducing significantly the number of non-null elements
  - it can avoid changes of HVDC set-points when they only allow earning a few MW on the margins of some CNECs.

##### injection-ra-sensitivity-threshold
- **Expected value**: numeric value, unit: [flow unit](business-parameters.md#objective-function-parameters) / MW
- **Default value**: 1e-6
- **Usage**: the injection sensitivity coefficients which are below the `injection-ra-sensitivity-threshold` will be
  considered equal to zero by the linear optimization problem.  
  The perks are the same as the two parameters above.

##### ra-range-shrinking
- **Expected value**: one of the following:
  - "DISABLED"
  - "ENABLED"
  - "ENABLED_IN_FIRST_PRAO_AND_CRAO"
- **Default value**: "DISABLED"
- **Usage**: CASTOR makes the approximation that range action sensitivities on CNECs are linear. However, in
  active+reactive computations, this approximation may be incorrect. The linear problem can thus find a worse solution
  than in its previous iteration.
  - **DISABLED**: if this situation occurs, the linear problem stops and returns the previous solution,
    see this schema : [Linear Remedial Actions Optimization](../algorithms/castor/linear-problem.md#algorithm).
  - **ENABLED**: this introduces two new behaviors to the iterating linear optimizer:
    1. If the linear problem finds a solution worse than in its previous iteration, it continues iterating.  
       When stop condition is met ([max-mip-iterations](#max-mip-iterations) reached, or two successive iterations have
       the same optimal RA set-points), then the problem returns the best solution it has found.
    2. At each new iteration, the range action's allowed range shrinks according to equations [described here](../algorithms/castor/linear-problem/core-problem-filler.md#shrinking-the-allowed-range).
       These equations have been chosen to force the linear problem convergence while allowing the RA to go
       back to its initial solution if needed.
  - **ENABLED_IN_FIRST_PRAO_AND_CRAO**:
    same as **ENABLED** but only for first preventive and curative RAO. This parameter value has been introduced because
    sensitivity computations in the second preventive RAO can be slow (due to the larger optimization perimeter), thus
    computation time loss may outweigh the gains of RA range shrinking.

##### linear-optimization-solver
These are parameters that tune the solver used to solve the MIP problem.

###### solver
- **Expected value**: one of the following:
  - "CBC"
  - "SCIP"
  - "XPRESS"
  - "GUROBI"
- **Default value**: "CBC"
- **Usage**: the solver called for optimizing the linear problem.  
  Note that theoretically all solvers supported by OR-Tools can be called, but the OpenRAO interface only allows CBC
  (open-source, Eclipse Public License 2.0), SCIP (open-source, Apache License 2.0), XPRESS and GUROBI (commercial) for the moment.  
  XPRESS and GUROBI require their respective native libraries to be installed and a valid license to be available.  
  If needed, other solvers can be easily added.

###### relative-mip-gap
- **Expected value**: double
- **Default value**: 0.0001
- **Usage**: the relative MILP (Mixed-Integer-Linear-Programming) target gap.  
  During branch-and-bound algorithm (only in MILP case), the solver will stop branching when this relative gap is
  reached between the best found objective function and the estimated objective function best bound.

###### solver-specific-parameters

- **Expected value**: String, space-separated parameters (keys and values) understandable by OR-Tools (for example "key1
  value1 key2 value2")
- **Default value**: empty
- **Usage**: this can be used to set solver-specific parameters, when the OR-Tools API and its generic parameters are
  not enough.

#### Network actions optimization parameters
These parameters (`topological-actions-optimization`) tune the [search-tree algorithm](../algorithms/castor.md#search-tree-algorithm)
when searching for the best network actions.

##### max-preventive-search-tree-depth
- **Expected value**: integer
- **Default value**: 2^32 -1 (max integer value)
- **Usage**: maximum search-tree depth for preventive optimization.  
  Applies to the preventive RAO.

##### max-curative-search-tree-depth
- **Expected value**: integer
- **Default value**: 2^32 -1 (max integer value)
- **Usage**: maximum search-tree depth for curative optimization.  
  Applies separately to each perimeter-specific curative RAO.

##### predefined-combinations
- **Expected value**: an array containing sets of network action IDs
- **Default value**: empty
- **Usage**: this parameter contains hints for the search-tree RAO, consisting of combinations of multiple network
  actions that the user considers interesting to test together during the RAO.  
  These combinations will be tested in the first search depth of the search-tree

![Search-tree-with-combinations](../_static/img/Search-tree-with-combinations.png){.forced-white-background}

##### skip-actions-far-from-most-limiting-element
- **Expected value**: true/false
- **Default value**: false
- **Usage**: whether the RAO should skip evaluating topological actions that are geographically far from the most
  limiting element at the time of the evaluation. Proximity is defined by the number of country boundaries separating
  the element from the topological action (see [max-number-of-boundaries-for-skipping-actions](#max-number-of-boundaries-for-skipping-actions)).  
  Setting this to true allows you to speed up the search tree RAO, while keeping a good precision, since topological
  actions that are far from the most limiting element have almost no impact on the minimum margin.

##### max-number-of-boundaries-for-skipping-actions
- **Expected value**: integer (>= 0)
- **Default value**: 2
- **Usage**: the maximum number of country boundaries between the most limiting element and the topological actions that
  shall be evaluated. The most limiting element is defined as the element with the minimum margin at **the time of this
  evaluation**.  
  If the most limiting element has nodes in two countries, the smallest distance is considered.  
  If the value is set to zero, only topological actions in the same country as the most limiting element will be
  evaluated in the search-tree.  
  If the value is set to 1, topological actions from direct neighbors will also be considered, etc.  
  *Note that the topology of the network is automatically deduced from the network file: countries sharing tie lines are
  considered direct neighbors; boundary lines are not considered linked (ie BE and DE are not considered neighbors, even
  though they share the Alegro line)*

##### allow-electrical-island-creation
- **Expected value**: boolean
- **Default value**: true
- **Usage**: configures whether islands can be created during the search-tree.  
  If set to false, islands will not be created during the search-tree.  
  If set to true, islands can be created during the search-tree.
- **WARNING**: even if the parameter is set to false, an island can still be created in the curative perimeter because of a network action taken in preventive.

#### Second preventive RAO parameters
These parameters (`second-preventive-rao`) tune the behavior of the [second preventive RAO](../algorithms/castor/rao-steps.md#second-preventive-rao).

##### execution-condition
- **Expected value**: one of the following:
  - "DISABLED"
  - "COST_INCREASE"
  - "POSSIBLE_CURATIVE_IMPROVEMENT"
- **Default value**: "DISABLED"
- **Usage**: configures whether a 2nd preventive RAO should be run after the curative RAO.  
  *Note: if there are automatons, and if a 2nd preventive RAO is run, then a 2nd automaton RAO is also run*
  - **DISABLED**: 2nd preventive RAO is not run
  - **COST_INCREASE**: a 2nd preventive RAO is run if the RAO's overall cost has increased after optimization compared to
    before optimization; for example due to a curative CNEC margin decreased in 1st preventive RAO and not reverted
    during curative RAO
  - **POSSIBLE_CURATIVE_IMPROVEMENT**: a 2nd preventive RAO is run only if it is possible to improve a curative perimeter,
    i.e. if the curative RAO stop criterion on at least one contingency is not reached.  
    This depends on the value of parameter [type](business-parameters.md#type):
    - **SECURE_FLOW**: 2nd preventive RAO is run if one curative perimeter is not secure after optimization
    - **MAX_MIN_MARGIN** or **MAX_MIN_RELATIVE_MARGIN**: 2nd preventive RAO is run if one curative perimeter reached an objective function value
      after optimization that is worse than the preventive perimeter's (decreased by [curative-min-obj-improvement](#curative-min-obj-improvement))

##### hint-from-first-preventive-rao
- **Expected value**: true/false
- **Default value**: false
- **Usage**: if set to true, the RAO will use the optimal combination of network actions found in the first preventive
  RAO, as a predefined combination ("hint") to test at the first search depth of the second preventive RAO. This way,
  if this combination is optimal in the 2nd preventive RAO as well, getting to the optimal solution will be much faster.

#### CNECs that should not be optimized
These parameters (`not-optimized-cnecs`) allow the activation of region-specific features, that de-activate the
optimization of specific CNECs in specific conditions.

##### do-not-optimize-curative-cnecs-for-tsos-without-cras
- **Expected value**: true/false
- **Default value**: false
- **Usage**: if this parameter is set to true, the RAO will detect TSOs not sharing any curative remedial actions (in
  the CRAC). During the curative RAO, these TSOs' CNECs will not be taken into account in the minimum margin objective
  function, unless the applied curative remedial actions decrease their margins (compared to their margins before
  applying any curative action).  
  If it is set to false, all CNECs are treated equally in the curative RAO.  
  This parameter has no effect on the preventive RAO.  
  This parameter should be set to true for CORE CC.

#### Load flow and sensitivity computation parameters
These parameters (`load-flow-and-sensitivity-computation`) configure the load flow and sensitivity computation providers
from inside the RAO.

##### load-flow-provider
- **Expected value**: String, should refer to a [PowSyBl load flow provider implementation](inv:powsyblcore:std:doc#simulation/loadflow/index)
- **Default value**: "OpenLoadFlow" (see [PowSyBl Open Load Flow](inv:powsyblopenloadflow:std:doc#index))
- **Usage**: the name of the load flow provider to use when a load flow is needed

##### sensitivity-provider
- **Expected value**: String, should refer to a [PowSyBl sensitivity provider implementation](inv:powsyblcore:std:doc#simulation/sensitivity/index)
- **Default value**: "OpenLoadFlow" (see [PowSyBl Open Load Flow](inv:powsyblopenloadflow:std:doc#index))
- **Usage**: the name of the sensitivity provider to use in the RAO

##### sensitivity-failure-overcost
- **Expected value**: numeric value, where the unit is that of the objective function
- **Default value**: 10000.0
- **Usage**: if the systematic sensitivity analysis fails (= diverged) due to a combination of remedial actions, its
  objective function assessment will be penalized by this value. In other words, the criterion for this combination of RA
  will be (e.g.) : minMargin - sensitivity-failure-overcost.  
  If this parameter is strictly positive, the RAO will discriminate the combinations of RA for which the systematic
  analysis didn't converge. The RAO might therefore put aside the solution with the best objective-function if it has
  lead to a sensitivity failure, and instead propose a solution whose objective-function is worse, but whose associated
  network is converging for all contingency scenarios.

##### sensitivity-parameters
- **Expected value**: SensitivityComputationParameters ([PowSyBl](inv:powsyblcore:std:doc#simulation/sensitivity/configuration) configuration)
- **Default value**: PowSyBl's default value (it is generally a bad idea to keep the default value for this parameter)
- **Usage**: sensitivity-parameters is the configuration of the PowSyBl sensitivity engine, which is used within OpenRAO.
  The underlying `load-flow-parameters` is also used whenever an explicit pure load flow computation is needed.

#### Multi-threading parameters
These parameters (`multi-threading`) allow you to run a RAO making the most out of your computation resources.

##### available-cpus
- **Expected value**: integer
- **Default value**: 1
- **Usage**: It should not exceed the number of cores of the computer on which the computation is made.
  Then it is used for:
  - number of contingency scenarios (auto + curative instants) to optimize in parallel.  
  - number of combination of remedial actions that the search-tree will investigate in
    parallel during the <ins>preventive</ins> RAO and <ins>automaton</ins> RAO.
  *Note that the more available cpus is configured, the more RAM is required by the RAO, and that the performance
  of the RAO might significantly decrease on a machine with limited memory resources.*

#### Pre-solve optional parameter

Adding a `pre-solve-parameters` block to the `open-rao-search-tree-parameters` extension will activate the
[DC pre-solve](../algorithms/castor/performance.md#dc-pre-solve): a faster search-tree with DC sensitivities runs
ahead of the main (AC) search-tree and proposes a network action combination, which is then used to guide or force
the AC search-tree. If this block is absent, the DC pre-solve is disabled, like other optional features (MNECs,
loop-flows, ...).

##### max-preventive-search-tree-depth
- **Expected value**: integer (>= 0)
- **Default value**: 0
- **Usage**: maximum search-tree depth of the DC pre-solve for preventive optimization. 0 disables the DC pre-solve
  for preventive optimization. The DC solution is used as defined by
  [preventive-solution-usage](#preventive-solution-usage).  
  Applies to the preventive RAO and to the second preventive RAO.  
  This parameter has no effect if the [sensitivity-parameters](#sensitivity-parameters) are already in DC or if the
  CRAC contains no network action.  
  See [DC pre-solve](../algorithms/castor/performance.md#dc-pre-solve) for details.

##### max-curative-search-tree-depth
- **Expected value**: integer (>= 0)
- **Default value**: 0
- **Usage**: same as [max-preventive-search-tree-depth](#max-preventive-search-tree-depth-1), for curative
  optimization. The usage of the DC solution is defined by [curative-solution-usage](#curative-solution-usage).  
  Applies separately to each perimeter-specific curative RAO.

##### preventive-solution-usage
- **Expected value**: one of the following:
  - "HINT"
  - "FORCED"
- **Default value**: "HINT"
- **Usage**: how the AC search-tree uses the network action combination found by the DC pre-solve:
  - **HINT**: the combination is added to the combinations tested at the first search depth, like a
    [predefined combination](#predefined-combinations). It is evaluated first, and the AC search-tree is otherwise
    unchanged.
  - **FORCED**: the combination is the only one tested at the first search depth. The following depths are explored
    as usual, starting from this combination.

  Applies to the preventive RAO and to the second preventive RAO.  
  This parameter has no effect if [max-preventive-search-tree-depth](#max-preventive-search-tree-depth-1) is 0.

##### curative-solution-usage
- **Expected value**: one of the following:
  - "HINT"
  - "FORCED"
- **Default value**: "HINT"
- **Usage**: same as [preventive-solution-usage](#preventive-solution-usage), for curative optimization.  
  This parameter has no effect if [max-curative-search-tree-depth](#max-curative-search-tree-depth-1) is 0.

#### Loop-flow optional parameter

Adding a LoopFlowParameters (`loop-flow-parameters`) to the `open-rao-search-tree-parameters` extension will activate [loop-flow constraints](../algorithms/castor/special-features/loop-flows.md).  
(The RAO will monitor the loop-flows on CNECs that have a LoopFlowThreshold extension.)  
The following parameters tune some of these constraints, the one which are implementation specific.
See also: [Modeling loop-flows and their virtual cost](../algorithms/castor/linear-problem/special-features/max-loop-flow-filler.md)  

##### ptdf-approximation
- **Expected value**: one of the following:
  - "FIXED_PTDF"
  - "UPDATE_PTDF_WITH_TOPO"
  - "UPDATE_PTDF_WITH_TOPO_AND_PST"
- **Default value**: "FIXED_PTDF"
- **Usage**: defines the frequency at which the PTDFs will be updated for the loop-flow computation.
  This parameter enables setting the desired trade-off between the accuracy of the loop-flow computation, and the
  computation time of the RAO.  
  - **FIXED_PTDF**: the PTDFs are computed only once at the beginning of the RAO.  
  - **UPDATE_PTDF_WITH_TOPO**: the PTDFs are re-computed for each new combination of topological actions (i.e.
    for each new node of the search-tree).  
  - **UPDATE_PTDF_WITH_TOPO_AND_PST**: the PTDFs are re-computed for each new combination of topological action and for
    each new combination of PST taps (i.e. for each iteration of the linear optimization).  
    *Note that this option is only relevant in AC load flow mode, as the UPDATE_PTDF_WITH_TOPO already maximizes accuracy in DC.*

##### constraint-adjustment-coefficient

- **Expected value**: numeric values, in [flow unit](business-parameters.md#objective-function-parameters)
- **Default value**: 0.0 MW / 0.0 A
- **Usage**: this parameter acts as a margin which tightens, in the linear optimization problem of RAO, the bounds of the
  loop-flow constraints. It conceptually behaves as the coefficient *cAdjustment* from the constraint below:  
  *abs(LoopFlow(cnec)) <= LoopFlowThreshold - cAdjustment*  
  This parameter is a safety margin that can absorb some approximations made in the linear
  optimization problem of the RAO (non-integer PSTs taps, flows approximated by sensitivity coefficients, etc.), and
  therefore increase the probability that the loop-flow constraints which are respected in the linear optimization
  problem, remain respected once the loop-flows are re-computed without the linear approximations.

##### violation-cost
- **Expected value**: numeric values, no unit (it applies as a multiplier for the constraint violation inside the
  objective function)
- **Default value**: 10.0
- **Usage**: this parameter is the cost of each excess of loop-flow. That is to say, if the loop-flows on one or several
  CNECs exceed the loop-flow threshold, a penalty will be added in the objective function of the RAO equal to:  
  *violation-cost x sum{cnec} excess-loop-flow(cnec)*

#### MNEC optional parameter

Adding a MnecParameters (`mnec-parameters`) to the `open-rao-search-tree-parameters` extension will activate [MNEC constraints](../algorithms/castor/linear-problem/special-features/mnec-filler.md).  
(The RAO will only monitor CNECs that are only ["monitored"](../input-data/crac/json.md#cnecs)).
The following parameters tune some of these constraints, the one which are implementation specific.

<a id="mnec-violation-cost"></a>
##### violation-cost

- **Expected value**: numeric values, no unit (it applies as a multiplier for the constraint violation inside the
  objective function)
- **Default value**: 10.0 (same as [loop-flow violation cost](#violation-cost))
- **Usage**: the penalty cost associated to the violation of a MNEC constraint.
  In order to avoid optimization infeasibility, the MNEC constraints are soft: they can be violated. These violations
  are penalized by a significant cost, in order to guide the optimizer towards a solution where - if possible - all
  MNECs' constraints are respected. The penalty injected in the objective function is equal to the violation (difference
  between actual margin and least acceptable margin) multiplied by this parameter.

<a id="mnec-violation-constraint-adjustment-coefficient"></a>
##### constraint-adjustment-coefficient

- **Expected value**: numeric values, in [flow unit](business-parameters.md#objective-function-parameters)
- **Default value**: 0.0
- **Usage**: this coefficient is here to mitigate the approximation made by the linear optimization (approximation = use
  of sensitivities to linearize the flows, rounding of the PST taps).  
  *Mcnec ≥ max(0 , m0cnec - acceptableDiminution) + constraintAdjustment*  
  With *constraintAdjustment* the so-called "constraint-adjustment-coefficient".  
  It tightens the MNEC constraint, in order to take some margin for that constraint to stay respected once the
  approximations are removed (i.e. taps have been rounded and real flow calculated)

#### Relative margins optional parameter
Adding a RelativeMarginsParameters (`relative-margins-parameters`) to the `open-rao-search-tree-parameters` extension is mandatory when [objective function is relative](business-parameters.md#type).  
The following parameters tune the constraints which are implementation specific.
See also: [Modeling the maximum minimum relative margin objective function](../algorithms/castor/linear-problem/objective-function-types/max-min-relative-margin-filler.md)

##### ptdf-approximation
- **Expected value**: one of the following:
  - "FIXED_PTDF"
  - "UPDATE_PTDF_WITH_TOPO"
  - "UPDATE_PTDF_WITH_TOPO_AND_PST"
- **Default value**: "FIXED_PTDF"
- **Usage**: defines the frequency at which the PTDFs will be updated for the relative margins computation.
  This parameter enables setting the desired trade-off between the accuracy of the relative margins computation, and the
  computation time of the RAO.
  - **FIXED_PTDF**: the PTDFs are computed only once at the beginning of the RAO.
  - **UPDATE_PTDF_WITH_TOPO**: the PTDFs are re-computed for each new combination of topological actions (i.e.
    for each new node of the search-tree).
  - **UPDATE_PTDF_WITH_TOPO_AND_PST**: the PTDFs are re-computed for each new combination of topological action and for
    each new combination of PST taps (i.e. for each iteration of the linear optimization).  
    *Note that this option is only relevant in AC load flow mode, as the UPDATE_PTDF_WITH_TOPO already maximizes accuracy in DC.*

##### ptdf-sum-lower-bound
- **Expected value**: numeric value, no unit (homogeneous to PTDFs)
- **Default value**: 0.01
- **Usage**: PTDF absolute sums are used as a denominator in the objective function. In order to prevent the objective
  function from diverging to infinity (resulting in unbounded problems), the denominator should be prevented from
  getting close to zero. This parameter acts as a lower bound to the denominator.

#### Min margin optional parameters

These parameters (`costly-min-margin-parameters`) are meant to be used in costly optimization only.
They are configured as a sub-object of the `open-rao-search-tree-parameters` extension.

##### shifted-violation-penalty

- **Expected value**: numeric positive value, no unit (monetary cost)
- **Default value**: 1000.0
- **Usage**: Monetary penalty taken in account for each MW or A of overload on the min margin, with respect to `shifted-violation-threshold`.

##### shifted-violation-threshold

- **Expected value**: numeric positive value, in MW or A unit (same as min margin)
- **Default value**: 0.0
- **Usage**: Shifts the security domain of the CNECs (only for costly optimization): each flow CNEC with a margin below `shifted-violation-threshold` will be considered as in violation during the linear RAO. This is meant to prevent the RAO from choosing set-points that make the min margin exactly equal to 0 (which might create rounding issues).

### FastRAO Parameters extension

This extension (`fast-rao-parameters`) is used to configure FastRAO specific parameters.

#### number-of-cnecs-to-add
- **Expected value**: integer, no unit
- **Default value**: 20 
- **Usage**: This value corresponds to the number of worst CNECs (in terms of margin) to be added to the set of considered CNECs at each iteration of FastRAO.

#### add-unsecure-cnecs
- **Expected value**: boolean
- **Default value**: false
- **Usage**: Indicates whether all unsecure CNECs are added to the set of considered CNECs at each iteration of FastRAO.

#### margin-limit
- **Expected value**: numeric value, in MW or A unit (depending on [flow unit](business-parameters.md#objective-function-parameters))
- **Default value**: 5
- **Usage**: If `add-unsecure-cnecs` is enabled, a CNEC will be considered unsecure if its margin is lower than `margin-limit`.

### Marmot Parameters extension

This extension (`marmot-parameters`) is used to configure Marmot specific parameters.

#### number-of-cnecs-to-add-per-virtual-cost-name
- **Expected value**: integer, no unit
- **Default value**: 20
- **Usage**: This value corresponds to the number of worst CNECs (in terms of margin) per virtual cost name to be added to the set of considered CNECs at each iteration of Marmot.

#### min-relative-improvement-on-margin
- **Expected value**: numeric value, in MW or A unit (depending on [flow unit](business-parameters.md#objective-function-parameters))
- **Default value**: 0.1
- **Usage**: Confidence coefficient to estimate the worst overload in the network against the worst overload among the critical CNECs. The MIP iterations stop only if the worst overload exceeds 100 + `min-relative-improvement-on-margin` % of the worst critical overload.

#### margin-window-to-consider
- **Expected value**: numeric value, in MW or A unit (depending on [flow unit](business-parameters.md#objective-function-parameters))
- **Default value**: 5.0
- **Usage**: This value corresponds to the distance to the worst margin beyond which we stop adding CNECs in MIP iterations.

#### max-mip-iterations
- **Expected value**: integer, no unit
- **Default value**: 10
- **Usage**: This values corresponds to the maximum number of iterations of the MIP.
- ⚠️ **Warning**: If MIP iterations end prematurely, there is no guarantee of result. 

#### number-of-threads
- **Expected value**: integer, no unit
- **Default value**: 1
- **Usage**: This value corresponds to the number of threads that will be used to run computations in parallel.

#### curative-range-actions-synchronization
- **Expected value**: true/false
- **Default value**: false
- **Usage**: Set to true when same curative range actions must be activated on all the timestamps at once with the same setpoint value.

#### curative-topological-actions-synchronization
- **Expected value**: true/false
- **Default value**: false
- **Usage**: Set to true when the same topological actions must be applied on all the timestamps at once.

## Examples
> ⚠️  **NOTE**  
> The following examples in JSON and YAML are not equivalent

::::{tabs}
:::{group-tab} JSON
~~~json
{
  "version" : "3.6",
  "extensions" : {
    "fast-rao-parameters" : {
      "number-of-cnecs-to-add" : 20,
      "add-unsecure-cnecs" : false,
      "margin-limit" : 5.0
    },
    "marmot-parameters" : {
      "number-of-cnecs-to-add-per-virtual-cost-name" : 25,
      "min-relative-improvement-on-margin" : 12.0,
      "margin-window-to-consider" : 7.0,
      "max-mip-iterations" : 13,
      "number-of-threads" : 4,
      "curative-range-actions-synchronization" : false,
      "curative-topological-actions-synchronization" : false
    },
    "open-rao-search-tree-parameters": {
      "objective-function" : {
        "curative-min-obj-improvement" : 0.0
      },
      "range-actions-optimization" : {
        "max-mip-iterations" : 5,
        "pst-sensitivity-threshold" : 0.01,
        "pst-model" : "APPROXIMATED_INTEGERS",
        "hvdc-sensitivity-threshold" : 0.01,
        "injection-ra-sensitivity-threshold" : 0.01,
        "linear-optimization-solver" : {
          "solver" : "CBC",
          "relative-mip-gap" : 0.001,
          "solver-specific-parameters" : "THREADS 10 MAXTIME 3000"
        }
      },
      "topological-actions-optimization" : {
        "max-preventive-search-tree-depth" : 2,
        "max-curative-search-tree-depth" : 2,
        "predefined-combinations" : [
          [ "na1", "na2" ],
          [ "na4", "na5", "na6" ]
        ],
        "skip-actions-far-from-most-limiting-element" : false,
        "max-number-of-boundaries-for-skipping-actions" : 2,
        "allow-electrical-island-creation": true
      },
      "multi-threading" : {
        "available-cpus" : 4
      },
      "second-preventive-rao" : {
        "execution-condition" : "POSSIBLE_CURATIVE_IMPROVEMENT",
        "hint-from-first-preventive-rao" : true
      },
      "load-flow-and-sensitivity-computation" : {
        "load-flow-provider" : "OpenLoadFlow",
        "sensitivity-provider" : "OpenLoadFlow",
        "sensitivity-failure-overcost" : 0.0,
        "sensitivity-parameters" : {
          "version" : "1.3",
          "load-flow-parameters" : {
            "version" : "1.11",
            "voltageInitMode" : "DC_VALUES",
            "transformerVoltageControlOn" : false,
            "phaseShifterRegulationOn" : true,
            "useReactiveLimits" : true,
            "twtSplitShuntAdmittance" : false,
            "shuntCompensatorVoltageControlOn" : false,
            "readSlackBus" : true,
            "writeSlackBus" : false,
            "dc" : false,
            "distributedSlack" : true,
            "balanceType" : "PROPORTIONAL_TO_GENERATION_P",
            "dcUseTransformerRatio" : true,
            "countriesToBalance" : [ "TR", "BE", "SI", "CH", "AL", "ES", "SK", "BA", "RO", "PT", "DE", "AT", "FR", "CZ", "ME", "NL", "PL", "GR", "IT", "UA", "HU", "BG", "MK", "HR", "RS" ],
            "componentMode" : "MAIN_CONNECTED",
            "hvdcAcEmulation" : true,
            "dcPowerFactor" : 1.0,
            "extensions" : {
              "open-load-flow-parameters" : {
                "plausibleActivePowerLimit" : 10000.0,
                "minPlausibleTargetVoltage" : 0.5,
                "maxPlausibleTargetVoltage" : 1.5,
                "maxNewtonRaphsonIterations" : 100,
                "newtonRaphsonConvEpsPerEq" : 1.0E-3,
                "slackBusSelectionMode" : "MOST_MESHED",
                "slackBusesIds" : [ ],
                "slackDistributionFailureBehavior" : "THROW",
                "lowImpedanceBranchMode" : "REPLACE_BY_ZERO_IMPEDANCE_LINE",
                "loadPowerFactorConstant" : false,
                "slackBusPMaxMismatch" : 1.0,
                "voltagePerReactivePowerControl" : false,
                "voltageInitModeOverride" : "NONE",
                "transformerVoltageControlMode" : "WITH_GENERATOR_VOLTAGE_CONTROL",
                "minRealisticVoltage" : 0.5,
                "maxRealisticVoltage" : 1.5,
                "reactiveRangeCheckMode" : "MAX"
              }
            }
          }
        }
      },
      "loop-flow-parameters" : {
        "ptdf-approximation" : "FIXED_PTDF",
        "constraint-adjustment-coefficient" : 10.0,
        "violation-cost" : 10.0
      },
      "mnec-parameters" : {
        "violation-cost" : 10.0,
        "constraint-adjustment-coefficient" : 1.0
      },
      "relative-margins-parameters" : {
        "ptdf-approximation" : "FIXED_PTDF",
        "ptdf-sum-lower-bound" : 0.01
      },
      "costly-min-margin-parameters" : {
        "shifted-violation-penalty": 1000.0,
        "shifted-violation-threshold": 0.0
      },
      "pre-solve-parameters" : {
        "max-preventive-search-tree-depth" : 0,
        "max-curative-search-tree-depth" : 0,
        "preventive-solution-usage" : "HINT",
        "curative-solution-usage" : "HINT"
      }
    }
  }
}
~~~
:::
:::{group-tab} iTools
Based on PowSyBl's [configuration mechanism](inv:powsyblcore:std:doc#user/configuration/index).
~~~yaml
search-tree-range-actions-optimization:
  max-mip-iterations: 5
  pst-sensitivity-threshold: 0.01
  pst-model: APPROXIMATED_INTEGERS

search-tree-linear-optimization-solver:
  solver: CBC

search-tree-topological-actions-optimization:
  max-preventive-search-tree-depth: 3
  max-curative-search-tree-depth: 3
  predefined-combinations: [
    [ "na1", "na2" ],
    [ "na4", "na5", "na6" ]
  ]
  relative-minimum-impact-threshold: 0.0
  absolute-minimum-impact-threshold: 2.0

search-tree-pre-solve-parameters:
  max-preventive-search-tree-depth: 0
  max-curative-search-tree-depth: 0
  preventive-solution-usage: HINT
  curative-solution-usage: HINT

search-tree-multi-threading:
  available-cpus: 4

search-tree-second-preventive-rao:
  execution-condition: POSSIBLE_CURATIVE_IMPROVEMENT
  hint-from-first-preventive-rao: true

search-tree-load-flow-and-sensitivity-computation:
  load-flow-provider: OpenLoadFlow
  sensitivity-provider: OpenLoadFlow

load-flow-default-parameters:
  voltageInitMode: DC_VALUES
  balanceType: PROPORTIONAL_TO_GENERATION_P
  countriesToBalance: AL,AT,BA,BE,BG,CH,CZ,DE,ES,FR,GR,HR,HU,IT,ME,MK,NL,PL,PT,RO,RS,SI,SK,UA
  update parameters to version 2.0 phaseShifterRegulationOn: true

open-loadflow-default-parameters:
  minPlausibleTargetVoltage: 0.5
  maxPlausibleTargetVoltage: 1.5
  plausibleActivePowerLimit: 10000
  newtonRaphsonConvEpsPerEq : 1.0E-2


fast-rao-parameters:
  number-of-cnecs-to-add: 20
  add-unsecure-cnecs: false
  margin-limit: 5.0
~~~
:::
::::

### RODA parameters

RODA implementation specific parameters ("roda-parameters"). Optional.

#### forced-preventive-actions-list

You can create an optional forced-preventive-actions-list to force some preventive actions before running the RAO.  
While this is equivalent to pre-processing the network file before running the RAO, it can be useful if
you want to test different preventive actions in an outside loop, without having to pre-process (and
eventually serialize) the network.  
Note that this is not currently supported in the yaml format.  
Also note that when using lazy networks, this will make all the networks load at the beginning of the RAO. So you may encounter memory issues.  

- **Expected value**: a list of PowSyBl Actions. In JSON, this should be represented by a serialized ActionList.
- **Default value**: empty array
- **Usage**: these actions will be applied on the network before running the RAO. In the case of time-coupled RAO,
  the actions will be applied for all timestamps.  
  Actions that cannot be applied (for example if the ID of the element is wrong) will be ignored (the issue will be logged in a warning).

#### Example
::::{tabs}
:::{group-tab} JSON
~~~json
"roda-parameters": {
  "forced-preventive-actions-list": {
    "version": "1.3",
    "actions": [
      {
        "type": "PHASE_TAP_CHANGER_TAP_POSITION",
        "id": "PRA_PST_BE",
        "transformerId": "BBE2AA1  BBE3AA1  1",
        "tapPosition": -16,
        "relativeValue": false,
        "side": "TWO"
      },
      {
        "type": "TERMINALS_CONNECTION",
        "id": "Open FR1 FR2",
        "elementId": "FFR1AA1  FFR2AA1  1",
        "open": true
      }
    ]
  }
}
~~~
:::
::::