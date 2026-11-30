# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 3.2.1: MAX_MIN_MARGIN objective function
  This feature covers the objective-function/type MAX_MIN_MARGIN.

  @fast @rao @ac @preventive-only @secure-flow
  Scenario: 3.2.1.0.a: SECURE_FLOW objective function: secure initially, no RA applied
  This test is used as a reference for positive margin objective function,for comparison with the tests with MAX_MIN_MARGIN objective function.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0.json"
    Given configuration file is "common/rao_parameters_pos_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 871.55 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 871.55 A
    Then 0 remedial actions are used in preventive

  @fast @rao @dc @preventive-only @secure-flow @linear
  Scenario: 3.2.1.0.b: use relevant number of decimals for margin and cost logging
  This test is used as a reference for positive margin stop criterion, for comparison with the tests with max margin stop criterion.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0_b.json"
    Given configuration file is "common/rao_parameters_pos_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "UNSECURED"
    Then the worst margin is -0.0001 MW with a tolerance of 0.00000001 MW
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be -0.0001 MW
    Then 0 remedial actions are used in preventive

  @fast @rao @ac @preventive-only @max-min-margin
  Scenario: 3.2.1.1: MAX_MIN_MARGIN objective function: secure initially, optimize
  Same as 3.2.1.0.a, but with MAX_MIN_MARGIN objective function.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0.json"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 1594.27 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 1594.27 A
    Then 2 remedial actions are used in preventive
    Then the remedial action "Open tie-line FR1 FR2" is used in preventive
    Then the remedial action "Open tie-line FR1 FR3" is used in preventive

  @fast @rao @ac @preventive-only @max-min-margin
  Scenario: 3.2.1.2: MAX_MIN_MARGIN objective function: maximum depth reached
  Same as 3.2.1.1, but only one RA is allowed: the worst margin is lower than in 5.1.1.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0.json"
    Given configuration file is "3_objective_functions/3_2_max_min_margin/rao_parameters_max_margin_max_depth.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 1149.24 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 1149.24 A
    Then 1 remedial actions are used in preventive
    Then the remedial action "Open tie-line FR1 FR2" is used in preventive

  @fast @rao @ac @preventive-only @max-min-margin
  Scenario: 3.2.1.3: MAX_MIN_MARGIN objective function: relative minimum impact threshold not reached
  Same as 3.2.1.1, but the parameter relative-minimum-impact-threshold is set at 50%. As the best RA improves the margin
  from 500 MW to 693 MW, the improvement is below 50%: no RA is activated.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0.json"
    Given configuration file is "3_objective_functions/3_2_max_min_margin/rao_parameters_max_margin_relative_min_impact.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 871.0 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 871.0 A
    Then 0 remedial actions are used in preventive

  @fast @rao @ac @preventive-only @max-min-margin
  Scenario: 3.2.1.4.a: MAX_MIN_MARGIN objective function: absolute minimum impact threshold reached
  Same as 3.2.1.1, but the parameter absolute-minimum-impact-threshold is set at 190 MW. As the best RA improves the margin
  from 500 MW to 693 MW, the improvement is more than 190 MW: the RA is activated.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0.json"
    Given configuration file is "3_objective_functions/3_2_max_min_margin/rao_parameters_max_margin_absolute_min_impact275_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 1594.0 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 1594.0 A
    Then 2 remedial actions are used in preventive
    Then the remedial action "Open tie-line FR1 FR2" is used in preventive
    Then the remedial action "Open tie-line FR1 FR3" is used in preventive

  @fast @rao @ac @preventive-only @max-min-margin
  Scenario: 3.2.1.4.b: MAX_MIN_MARGIN objective function: absolute minimum impact threshold not reached
  Same as 3.2.1.1, but the parameter absolute-minimum-impact-threshold is set at 195 MW. As the best RA improves the margin
  from 500 MW to 693 MW, the improvement is below 195 MW: no RA is activated.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "3_objective_functions/3_2_max_min_margin/crac_3_2_1_0.json"
    Given configuration file is "3_objective_functions/3_2_max_min_margin/rao_parameters_max_margin_absolute_min_impact280_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 871.0 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 871.0 A
    Then 0 remedial actions are used in preventive