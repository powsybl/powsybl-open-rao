# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 2.2.2.2: Handle CSE's HVDCs with range actions on injections
  This feature covers CSE HVDCs modelled as injection range actions. It checks the same cases as
  2.2.2.1 (preventive and curative perimeters, outage CNECs, negative setpoint, PST filtering) for
  an HVDC defined as an injection range action.

  @fast @rao @dc @preventive-only @hvdc @max-min-margin
  Scenario: 2.2.2.2.1: UCTE HVDC as InjectionRangeAction with one preventive CNEC
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_1.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1406 MW in preventive
    Then the worst margin is 380 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 380 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin
  Scenario: 2.2.2.2.2: UCTE HVDC as InjectionRangeAction with two preventive CNECs
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_2.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1985 MW in preventive
    Then the worst margin is 172 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 172 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 172 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin
  Scenario: 2.2.2.2.3: UCTE HVDC as InjectionRangeAction with PST range action and two preventive CNECs
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_3.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 828 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 15 in preventive
    Then the worst margin is 187 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 187 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 190 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin
  Scenario: 2.2.2.2.4: UCTE HVDC as InjectionRangeAction with outage CNEC
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_4.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 929 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 14 in preventive
    Then the worst margin is 176 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 176 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - outage" after PRA should be 191 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 191 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 225 MW

  @fast @rao @dc @contingency-scenarios @hvdc @max-min-margin
  Scenario: 2.2.2.2.5: UCTE HVDC as InjectionRangeAction with one curative perimeter
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_5.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1230 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 10 in preventive
    # Worst CNEC is preventive so CRA_HVDC does no longer need to be activated
    Then 0 remedial actions are used after "co1_be1_fr5" at "curative"
    Then the worst margin is 186 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - outage" after PRA should be 191 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 186 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 191 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 329 MW

  @fast @rao @dc @contingency-scenarios @hvdc @max-min-margin
  Scenario: 2.2.2.2.6: UCTE HVDC as InjectionRangeAction with two curative perimeters and negative initial flow
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_6.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1661 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 3 in preventive
    # Worst CNEC is outage so CRA_HVDC does no longer need to be activated after co1_be1_fr5
    Then 0 remedial actions are used after "co1_be1_fr5" at "curative"
    # Worst CNEC is outage so CRA_HVDC only needs its set-point to be 1946 and not 2000 after co2_be1fr5_be4fr5
    Then the setpoint of RangeAction "CRA_HVDC" should be 1946 MW after "co2_be1fr5_be4fr5" at "curative"
    Then the worst margin is 110 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 127 MW
    Then the margin on cnec "nl2_be3_co2 - NNL2AA11->BBE3AA11  - co2_be1fr5_be4fr5 - outage" after PRA should be 111 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - outage" after PRA should be 110 MW
    Then the margin on cnec "nl2_be3_co2 - NNL2AA11->BBE3AA11  - co2_be1fr5_be4fr5 - curative" after CRA should be 111 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 110 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 285 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin
  Scenario: 2.2.2.2.7: UCTE HVDC as InjectionRangeAction with a negative optimal setpoint
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_7.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be -353 MW in preventive
    Then the worst margin is 47 MW
    Then the margin on cnec "de2_de3_n - DDE2AA11->DDE3AA11 - preventive" after PRA should be 47 MW

  @fast @rao @dc @contingency-scenarios @hvdc @max-min-margin
  Scenario: 2.2.2.2.8: UCTE HVDC as InjectionRangeAction and PST filtering
    Given network file is "common/network_16nodes_with_ucte_hvdc.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_2_8.xml"
    Given configuration file is "common/rao_parameters_max_margin_megawatt_dc.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_creation_parameters_2_2_2_2_8.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "CRA_HVDC" should be 1406 MW after "co1_be1_fr5" at "curative"
    Then the worst margin is 285 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 285 MW
