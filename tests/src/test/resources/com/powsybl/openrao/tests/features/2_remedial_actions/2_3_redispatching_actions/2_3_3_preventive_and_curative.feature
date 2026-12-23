# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 2.3.3: Redispatching action in preventive and curative
  Similar to 2.3.1, but in this feature we cover cases where redispatching actions are available in preventive and curative.

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.3.1: Case with curative redispatching actions available on the same generator as preventive redispatching action.
  Same case as 2.3.1.7, but this time we add a contingency where the line "FFR1AA1  FFR2AA1  1" is opened.
  The interconnection "BBE2AA1  FFR2AA1  1" is optimized in preventive and the French line "FFR2AA1  FFR3AA1  1" is optimized in curative.
  In preventive the interconnection is overloaded by 500.0MW -> move 500MW of prod from FR -> BE.
  In curative, the loss of the line "FFR1AA1  FFR2AA1  1" make all the current pass through the line "FFR2AA1  FFR3AA1  1" -> it gets overloaded by 400MW
  The preventive bid is cheaper but we only have 500MW available -> we have to activate 400MW from the curative bid.
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_3_1.json"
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

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.3.2: Only use preventive if the bid provide enough power to secure curative perimeter too
  Same case as 2.3.3.1, but the preventive bid is still cheaper AND now has 1000MW available.
  -> only use the preventive bid to secure the curative perimeter too as it is the cheapest option.
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_3_2.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0.0 MW
    Then 1 remedial actions are used in preventive
    Then 0 remedial actions are used after "contingency1" at "curative"
    Then the setpoint of RangeAction "redispatchingActionPreventive" should be 900.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionCurative" should be 0.0 MW after "contingency1" at "curative"
    Then the margin on cnec "cnecBeFr - preventive" after CRA should be 400 MW
    Then the margin on cnec "cnecFr2Fr3 - curative" after CRA should be 0 MW
    # 900*5=4500
    Then the value of the objective function after PRA should be 4500.0

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.3.3: Use the cheaper preventive bid and complete with curative
  Same case as 2.3.3.1, but the preventive bid is cheaper and now has 700MW available.
  -> use the preventive bid to the maximum and then complete with the curative bid.
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_3_3.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0.0 MW
    Then 1 remedial actions are used in preventive
    Then 1 remedial actions are used after "contingency1" at "curative"
    Then the setpoint of RangeAction "redispatchingActionPreventive" should be 700.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionCurative" should be 200.0 MW after "contingency1" at "curative"
    Then the margin on cnec "cnecBeFr - preventive" after CRA should be 200 MW
    Then the margin on cnec "cnecFr2Fr3 - curative" after CRA should be 0 MW
    # 700*5+200*1000=23500
    Then the value of the objective function after PRA should be 23500.0

  @fast @rao @dc @redispatching @preventive-only @costly @linear
  Scenario: 2.3.3.4: Do not use preventive action to secure curative if the preventive bid is more expensive
  Same case as 2.3.3.1, but the preventive bid has 1000MW available but is more expense.
  Should only use enough of the preventive bid to secure the preventive perimeter and then use the curative bid
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_3_4.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_dc_0_shifted_threshold.json"
    When I launch rao
    Then the worst margin is 0.0 MW
    Then 1 remedial actions are used in preventive
    Then 1 remedial actions are used after "contingency1" at "curative"
    Then the setpoint of RangeAction "redispatchingActionPreventive" should be 500.0 MW in preventive
    Then the setpoint of RangeAction "redispatchingActionCurative" should be 400.0 MW after "contingency1" at "curative"
    Then the margin on cnec "cnecBeFr - preventive" after CRA should be 0 MW
    Then the margin on cnec "cnecFr2Fr3 - curative" after CRA should be 0 MW
    # 500*100+400*5=52000
    Then the value of the objective function after PRA should be 52000.0
