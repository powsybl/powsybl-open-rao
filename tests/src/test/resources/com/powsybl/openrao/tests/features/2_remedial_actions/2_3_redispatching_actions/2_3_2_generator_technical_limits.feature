# Copyright (c) 2026, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 2.3.2: Generator unit technical limits

  @fast @rao @dc @redispatching @preventive-only @costly
  Scenario: 2.3.2.1: Redispatching is NOT limited by the PMax of a generator defined in the network
  Originally all the production (3000MW) is on "FFR3AA1 _generator" all the consumption on "BBE3AA1 _load"
  -> everything go through the "interconnection" "BBE2AA1  FFR2AA1  1". In the CRAC the threshold of the line is set to 0 MW.
  The power needs to be completely redirected with the redispatching action -> Start up the generator "BBE1AA1 _generator" and set it to 3000MW
  satisfy the consumption needs on "BBE3AA1 _load" and up the consumption on "FFR1AA1 _load" to 3000 MW to absorb "FFR3AA1 _generator" production.
  -> nothing needs to go through the interconnection.

  In particular in this test we check that:
  - Even if BBE1AA1 _generator's Pmax is set to 2500MW, the RAO does not listen to the limit and is only limited by the range defined in the CRAC !
  - "BBE1AA1 _generator" is initially shut down but it can be started up by the RAO.
    Given network file is "4_time_coupled/6Nodes_Pmax2500.xiidm"
    Given crac file is "2_remedial_actions/2_3_redispatching/crac_2_3_2_1.json"
    Given configuration file is "2_remedial_actions/2_3_redispatching/rao_parameters_min_cost_megawatt_dc.json"
    When I launch rao
    Then 1 remedial actions are used in preventive
    Then the setpoint of RangeAction "redispatchingAction" should be 3000.0 MW in preventive
    # 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the value of the objective function after PRA should be 150010.0
    Then the margin on cnec "cnecBeFr" after PRA should be 0.0 MW
