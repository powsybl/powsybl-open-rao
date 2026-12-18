# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 2.3.1: Basic redispatching actions (free and costly)
  This feature covers basic redispatching actions, both free (max margin) and costly (min cost). It
  checks redispatching on a 2-node network, unbalanced redispatching, multiple redispatching actions
  keeping the network balanced, a disconnected generator, and that redispatching is not limited by
  the PMax of a generator defined in the network.

  @fast @rao @dc @redispatching @preventive-only @max-min-margin @linear
  Scenario: 2.3.1.1.a: Extremely basic redispatching on 2 nodes network - maxMargin
  Two nodes containing one generator each, and linked by an overloaded line.
  One generator produces 1000, the other produces -1000.
  The objective is to maximize the min margin => shut down both generators.
  Redispatching action's chosen setpoint = -1000: on FRR1AA1 -> -1000 + setpoint * 1 = 0, on FRR2 -> 1000 + setpoint * -1 = 0.
    Given network file is "2_remedial_actions/2_3_redispatching/network_2nodes.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_1.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the worst margin is 300 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the initial margin on cnec "cnecFr1Fr2Preventive" should be -700 MW
    Then 1 remedial actions are used in preventive
    Then the remedial action "redispatchingAction" is used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be -1000.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be 300 MW

  @fast @rao @dc @redispatching @preventive-only @max-min-margin @linear
  Scenario: 2.3.1.1.bis: Extremely basic redispatching on 2 nodes network - maxMargin - load
  Exact same situation but with loads instead of generators.
    Given network file is "2_remedial_actions/2_3_redispatching/network_2nodes_load.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_1_load.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the worst margin is 300 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the initial margin on cnec "cnecFr1Fr2Preventive" should be -700 MW
    Then 1 remedial actions are used in preventive
    Then the remedial action "redispatchingAction" is used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be -1000.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be 300 MW

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.2: Extremely basic redispatching on 2 nodes network - minCost
  Network from 2.3.1.1.a, but objective function minCost.
  The initial setpoint is 1000, it is then updated to 300.0 (because the threshold of the line FR1 FR2 is 300)
  After optim => 1000 + redispatching volume = 300 => redispatching = -700 MW
  Total cost : 10 for activation + 50 * 700 MW = 35010
  MIP stops at 300MW -> just enough to secure the network for the cheapest price.
    Given network file is "2_remedial_actions/2_3_redispatching/network_2nodes.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_1.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used in preventive
    Then the remedial action "redispatchingAction" is used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be -700.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be 0.0 MW
    Then the value of the objective function after PRA should be 35010.0

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.2.bis: Extremely basic redispatching on 2 nodes network - minCost with shifted threshold
  Same scenario as 2.3.1.2 but the "shifted-threshold" is set to 10 meaning that the MIP consider the CNEC secured once the
  margin is >= 10 MW.
    Given network file is "2_remedial_actions/2_3_redispatching/network_2nodes.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_1.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_megawatt_dc.json"
    When I launch rao
    Then the worst margin is 10 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used in preventive
    Then the remedial action "redispatchingAction" is used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be -710.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be 10.0 MW
    Then the value of the objective function after PRA should be 35510.0

  @fast @rao @dc @redispatching @preventive-only @max-min-margin @linear
  Scenario: 2.3.1.3: Unbalanced redispatching
  Only one redispatching action available: with a key equal to 1 on FR1 and -0.7 on FR2.
  The sum of the key do not sum up to 1. It's impossible to respect injection balance constraint with a variation != 0.
  The RAO chose to not apply the action.
    Given network file is "2_remedial_actions/2_3_redispatching/network_3nodes.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_3.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the worst margin is -267 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "UNSECURED"
    Then the initial margin on cnec "cnecFr1Fr2Preventive" should be -267 MW
    Then 0 remedial actions are used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be 0.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be -267.0 MW

  @fast @rao @dc @redispatching @preventive-only @max-min-margin @linear
  Scenario: 2.3.1.4: Multiple redispatching actions keep network balanced - max min margin
  Both redispatching actions have distribution keys that do not sum to 0, the actions have to be activated together to
  compensate each other, and the result is optimal when all generators are shut down.
  Injection balance constraint is satisfied 1000*(1+1)-1000*(1+1)=0
    Given network file is "2_remedial_actions/2_3_redispatching/network_4nodes.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_4.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the worst margin is 500 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 2 remedial actions are used in preventive
    Then the remedial action "redispatchingActionFR1FR3" is used in preventive
    Then the remedial action "redispatchingActionFR2FR4" is used in preventive
    Then the setpoint of RangeAction "redispatchingActionFR1FR3" should be -1000.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionFR2FR4" should be 1000.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be 500.0 MW

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.5: Multiple redispatching actions keep network balanced with more "complex" keys - min cost
  One redispatching action that acts on two generators with keys 1 and -0.7 and one on one generator with key 0.6.
  Redispatch range action setpoint:
  - redispatchingActionFR1FR2: 1000 + 1 * setpoint = -700 * -0.7 * setpoint = 512 => setpoint = -488
  - redispatchingActionFR3: -300 + 0.6 * setpoint = -256 => setpoint = 244
  Injection balance constraint is respected:
      => 488*(1-0.7)-244*0.6 = 0
  Objective function breakdown: 10+488*50+10+244*50 = 36620
    Given network file is "2_remedial_actions/2_3_redispatching/network_3nodes.uct"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_5.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_megawatt_dc.json"
    When I launch rao
    Then the worst margin is 9.87 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the initial margin on cnec "cnecFr1Fr2Preventive" should be -267 MW
    Then 2 remedial actions are used in preventive
    Then the setpoint of RangeAction "redispatchingActionFR1FR2" should be -488.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionFR3" should be 244.0 MW in preventive
    Then the margin on cnec "cnecFr1Fr2Preventive" after PRA should be 9.87 MW
    Then the value of the objective function after PRA should be 36620.0

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.6: Redispatching with disconnected generator
  A simple three nodes network where all the prod is on FFR2AA1 and all the load is on FFR1AA1.
  The generator FFR3AA1 is disconnected so the redispatchingActionFR3 won't be used so the RAO can't use redispatchingActionFR1 either
  because it won't be able to satisfy the injection balancing constraint.
    Given network file is "2_remedial_actions/2_3_redispatching/network_3nodes_ffr3aa1_disconnected.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_6.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_megawatt_dc.json"
    When I launch rao
    Then the worst margin is -366.67 MW
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "UNSECURED"
    Then the initial setpoint of RangeAction "redispatchingActionFR1" should be 0.0
    Then the setpoint of RangeAction "redispatchingActionFR1" should be 0.0 MW in preventive
    Then 0 remedial actions are used in preventive

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.7: Generator's power setpoint does not respect the distribution keys of redispatching action
  Originally all the production (3000MW) is on "FFR3AA1 _generator" all the consumption on "BBE3AA1 _load"
  -> everything go through the "interconnection" "BBE2AA1  FFR2AA1  1". In the CRAC the threshold of the line is set to 2500 MW.
  The redispatching action act on the generator "FFR3AA1 _generator" with key -1 and "BBE1AA1 _generator" with key 1.
  The generator "BBE1AA1 _generator" setpoint is initially 0.0.
    => 0.0/1 != 3000/-1 -> the initial setpoint does not respect the distribution key but it's okay.
  Solution: To secure the network, the RAO shutdown "FFR3AA1 _generator" and 500MW of the production to area "BE" to lighten the load on the interconnection
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_7.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0.0 MW
    Then its security status should be "SECURED"
    Then 1 remedial actions are used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be 500.0 MW in preventive
    # 10 (activation) + 50 * 500 MW (variation) = 25010
    Then the value of the objective function after PRA should be 25010.0
    Then the margin on cnec "cnecBeFr" after PRA should be 0.0 MW

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.8: Several redispatching action on the same generator
  Same case as 2.3.1.7, but we have two redispatching actions on the same generators.
  The rao should use up the cheaper one first (max 200MW) and then use the more expensive one.
  The first 200MW cost 5 per MW and the other 300 MW cost 50/MW.
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_8.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0.0 MW
    Then its security status should be "SECURED"
    Then 2 remedial actions are used in preventive
    Then the setpoint of RangeAction "redispatchingActionCheap" should be 200.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionExpensive" should be 300.0 MW in preventive
    # 50 * 300 MW (expensive bid) + 5 * 200 MW (cheap bid) = 16000
    Then the value of the objective function after PRA should be 16000.0
    Then the margin on cnec "cnecBeFr" after PRA should be 0.0 MW

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.1.9: Case with curative redispatching actions
  Same case as 2.3.1.7, but this time we add a contingency where the line "FFR1AA1  FFR2AA1  1" is opened.
  The interconnection "BBE2AA1  FFR2AA1  1" is optimized in preventive and the French line "FFR2AA1  FFR3AA1  1" is optimized in curative.
  In preventive the interconnection is overloaded by 500.0MW -> move 500MW of prod from FR -> BE.
  In curative, the loss of the line "FFR1AA1  FFR2AA1  1" make all the current pass by the line "FFR2AA1  FFR3AA1  1" -> it gets overloaded
  The preventive bid is cheaper but we only have 500MW available -> we have to activate 400MW from the curative bid.
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_1_9.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0.0 MW
    Then 1 remedial actions are used in preventive
    Then 1 remedial actions are used after "contingency1" at "curative"
    Then the setpoint of RangeAction "redispatchingActionPreventive" should be 500.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionCurative" should be 400.0 MW after "contingency1" at "curative"
    Then the margin on cnec "cnecBeFr - preventive" after CRA should be 0 MW
    Then the margin on cnec "cnecFr2Fr3 - curative" after CRA should be 0 MW
    # 500*5+400*100=42500
    Then the value of the objective function after PRA should be 42500.0

