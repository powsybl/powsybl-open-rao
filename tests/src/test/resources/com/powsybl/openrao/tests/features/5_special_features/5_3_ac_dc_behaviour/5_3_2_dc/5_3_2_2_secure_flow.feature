# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 5.3.2.2: Computation with SECURE_FLOW objective function: manage AC/DC modes from configuration
  This feature covers the parameter load-flow-parameters/dc, from the RaoParameters.

  @fast @rao @ac @preventive-only @secure-flow @linear
  Scenario: 5.3.2.2.1.1: secure with AC config
    Given network file is "common/network_12nodes.uct" for CORE CC
    Given crac file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/crac_5_3_2_2_1_1.json"
    Given configuration file is "common/rao_parameters_pos_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 38.0 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - N-1 NL1-NL3 - curative" after PRA should be 38.0 A
    Then the remedial action "PRA_PST_BE" is used in preventive
    Then the tap of PstRangeAction "PRA_PST_BE" should be 4 in preventive

  @fast @rao @dc @preventive-only @secure-flow @linear
  Scenario: 5.3.2.2.1.2: secure with DC config
  Same as 5.3.2.2.1 but computation in DC
    Given network file is "common/network_12nodes.uct" for CORE CC
    Given crac file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/crac_5_3_2_2_1_1.json"
    Given configuration file is "common/rao_parameters_pos_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 32 MW
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - N-1 NL1-NL3 - curative" after PRA should be 32 MW
    Then the remedial action "PRA_PST_BE" is used in preventive
    Then the tap of PstRangeAction "PRA_PST_BE" should be 4 in preventive

  @fast @rao @ac @preventive-only @secure-flow @linear
  Scenario: 5.3.2.2.2.1: failure with AC config without fallback
    Given network file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/network_12nodes_diverging.uct"
    Given crac file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/crac_5_3_2_2_1_1.json"
    Given configuration file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/rao_parameters_pos_margin_ampere_ac_divergence.json"
    When I launch rao
    Then the calculation fails
    Then the execution details should be "Initial sensitivity analysis failed"
    Then its security status should be "UNSECURED"

  @fast @rao @dc @preventive-only @secure-flow @linear
  Scenario: 5.3.2.2.2.2: no failure with DC config
  Same case as 4.3.2.1 but in DC.
    Given network file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/network_12nodes_diverging.uct"
    Given crac file is "5_special_features/5_3_ac_dc_behaviour/5_3_2_dc/crac_5_3_2_2_1_1.json"
    Given configuration file is "common/rao_parameters_pos_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 32.0 MW
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - N-1 NL1-NL3 - curative" after PRA should be 32.0 MW
    Then the remedial action "PRA_PST_BE" is used in preventive
    Then the tap of PstRangeAction "PRA_PST_BE" should be 4 in preventive