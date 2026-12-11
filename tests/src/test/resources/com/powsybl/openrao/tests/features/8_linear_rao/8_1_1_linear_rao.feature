# Copyright (c) 2026, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: LinearRAO
  This feature gathers tests from other US that meet the conditions to run using the LinearRAO
  engine rather that CASTOR.

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.1: Do not select French PST, because of max-curative-ra
  Duplicate of 2.2.1.4.1 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_1.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_1.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 2 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_de" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1664 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.2: Only select German PST, because of max-curative-ra
  Duplicate of 2.2.1.4.2 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_2.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_1.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_de" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1626 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.3: Only select Belgian PST, because of max-curative-ra
  Duplicate of 2.2.1.4.3 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_3.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_3.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1328 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.4: Only select French PST, because of max-curative-ra
  Duplicate of 2.2.1.4.4 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_1.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_3.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_fr" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1414 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.5: Do not select second PST, because of max-curative-pst-to-tso
  Duplicate of 2.2.1.4.5 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_5.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_5.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 2 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be1" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be3" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1664 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.6: Only select third PST, because of max-curative-pst-to-tso
  Duplicate of 2.2.1.4.6 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_6.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_5.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be3" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1626 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.7:  Only select first PST, because of max-curative-pst-to-tso
  Duplicate of 2.2.1.4.7 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_7.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_7.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be1" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1328 A

  @fast @rao @ac @contingency-scenarios @max-min-margin @linear
  Scenario: 8.1.1.8: Only select second PST, because of max-curative-pst-to-tso
  Duplicate of 2.2.1.4.8 with no preventive CNEC and increased outage threshold so curative CNECs are limiting.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_3psts_null_initial_taps.uct"
    Given crac file is "8_linear_rao/cbcora_2_2_1_4_5.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_linear.json"
    Given crac creation parameters file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/crac_creation_parameters_2_2_1_4_7.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be2" should be 16 after "CO1_fr2_fr3_1" at "curative"
    Then the margin on cnec "fr1_fr4_CO1_DIR - curative" after CRA should be 1414 A

  @fast @rao @dc @costly @time-coupled @linear
  Scenario: 8.1.1.9: Min-on time + Min-off time + leadTime + lagtime
  Duplicate of 4.1.6.4.
    Given configuration file is "8_linear_rao/rao_parameters_min_cost_megawatt_dc_0_shift_penalty_100_linear.json"
    Given crac files are in folder "4_time_coupled/4_1_generator_constraints/4_1_2_6"
    Given network files are in folder "4_time_coupled"
    Given time-coupled constraints are in file "4_time_coupled/4_1_generator_constraints/time-coupled-constraints-4_1_6_4.json" and rao inputs without LazyNetworks are:
      | Timestamp        | Network               | CRAC                   |
      | 2025-11-04 00:30 | 6Nodes_Pmin1000.xiidm | crac_202511040030.json |
      | 2025-11-04 01:30 | 6Nodes_Pmin1000.xiidm | crac_202511040130.json |
      | 2025-11-04 02:30 | 6Nodes_Pmin1000.xiidm | crac_202511040230.json |
      | 2025-11-04 03:30 | 6Nodes_Pmin1000.xiidm | crac_202511040330.json |
      | 2025-11-04 04:30 | 6Nodes_Pmin1000.xiidm | crac_202511040430.json |
      | 2025-11-04 06:30 | 6Nodes_Pmin1000.xiidm | crac_202511040630.json |
      | 2025-11-04 07:30 | 6Nodes_Pmin1000.xiidm | crac_202511040730.json |
      | 2025-11-04 05:30 | 6Nodes_Pmin1000.xiidm | crac_202511040530.json |
      | 2025-11-04 08:30 | 6Nodes_Pmin1000.xiidm | crac_202511040830.json |
      | 2025-11-04 09:30 | 6Nodes_Pmin1000.xiidm | crac_202511040930.json |
      | 2025-11-04 10:30 | 6Nodes_Pmin1000.xiidm | crac_202511041030.json |
      | 2025-11-04 11:30 | 6Nodes_Pmin1000.xiidm | crac_202511041130.json |
      | 2025-11-04 12:30 | 6Nodes_Pmin1000.xiidm | crac_202511041230.json |
      | 2025-11-04 13:30 | 6Nodes_Pmin1000.xiidm | crac_202511041330.json |
      | 2025-11-04 14:30 | 6Nodes_Pmin1000.xiidm | crac_202511041430.json |
      | 2025-11-04 15:30 | 6Nodes_Pmin1000.xiidm | crac_202511041530.json |
      | 2025-11-04 16:30 | 6Nodes_Pmin1000.xiidm | crac_202511041630.json |
      | 2025-11-04 17:30 | 6Nodes_Pmin1000.xiidm | crac_202511041730.json |
      | 2025-11-04 18:30 | 6Nodes_Pmin1000.xiidm | crac_202511041830.json |
      | 2025-11-04 19:30 | 6Nodes_Pmin1000.xiidm | crac_202511041930.json |
      | 2025-11-04 20:30 | 6Nodes_Pmin1000.xiidm | crac_202511042030.json |
      | 2025-11-04 21:30 | 6Nodes_Pmin1000.xiidm | crac_202511042130.json |
      | 2025-11-04 22:30 | 6Nodes_Pmin1000.xiidm | crac_202511042230.json |
      | 2025-11-04 23:30 | 6Nodes_Pmin1000.xiidm | crac_202511042330.json |
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    # Timestamp 00:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 00:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 00:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 00:30" is 3000.0 MW
    # Timestamp 01:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 01:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 01:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 01:30" is 3000.0 MW
    # Timestamp 02:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 02:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 02:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 02:30" is 3000.0 MW
    # Timestamp 03:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 03:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 03:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 03:30" is 3000.0 MW
    # Timestamp 04:30: 10 (activation) + 50 * 1000 MW (variation) = 50010
    Then the total cost for timestamp "2025-11-04 04:30" is 50010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 04:30" is 1000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 04:30" is 1000.0 MW
    # Timestamp 05:30: 10 (activation) + 50 * 1000 MW (variation) = 50010
    Then the total cost for timestamp "2025-11-04 05:30" is 50010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 05:30" is 1000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 05:30" is 1000.0 MW
    # Timestamp 06:30: 10 (activation) + 50 * 1000 MW (variation) = 50010
    Then the total cost for timestamp "2025-11-04 06:30" is 50010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 06:30" is 1000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 06:30" is 1000.0 MW
    # Timestamp 07:30: 10 (activation) + 50 * 1000 MW (variation) = 50010
    Then the total cost for timestamp "2025-11-04 07:30" is 50010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 07:30" is 1000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 07:30" is 1000.0 MW
    # Timestamp 08:30: 10 (activation) + 50 * 1100 MW (variation) = 55010
    Then the total cost for timestamp "2025-11-04 08:30" is 55010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 08:30" is 1100.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 08:30" is 1100.0 MW
    # Timestamp 09:30: 10 (activation) + 50 * 1100 MW (variation) = 55010
    Then the total cost for timestamp "2025-11-04 09:30" is 55010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 09:30" is 1100.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 09:30" is 1100.0 MW
    # Timestamp 10:30: 10 (activation) + 50 * 1100 MW (variation) = 55010
    Then the total cost for timestamp "2025-11-04 10:30" is 55010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 10:30" is 1100.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 10:30" is 1100.0 MW
    # Timestamp 11:30: 10 (activation) + 50 * 1100 MW (variation) = 55010
    Then the total cost for timestamp "2025-11-04 11:30" is 55010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 11:30" is 1100.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 11:30" is 1100.0 MW
    # Timestamp 12:30: 10 (activation) + 50 * 1100 MW (variation) = 55010
    Then the total cost for timestamp "2025-11-04 12:30" is 55010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 12:30" is 1100.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 12:30" is 1100.0 MW
    # Timestamp 13:30: 1100 MW * 100 (overload of 1100 MW, shifted violation penalty of 100) = 110000
    Then the total cost for timestamp "2025-11-04 13:30" is 110000.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 13:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 13:30" is 0.0 MW
    # Timestamp 14:30: 1100 MW * 100 (overload of 1100 MW, shifted violation penalty of 100) = 110000
    Then the total cost for timestamp "2025-11-04 14:30" is 110000.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 14:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 14:30" is 0.0 MW
    # Timestamp 15:30: 1100 MW * 100 (overload of 1100 MW, shifted violation penalty of 100) = 110000
    Then the total cost for timestamp "2025-11-04 15:30" is 110000.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 15:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 15:30" is 0.0 MW
    # Timestamp 16:30:
    Then the total cost for timestamp "2025-11-04 16:30" is 0.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 16:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 16:30" is 0.0 MW
    # Timestamp 17:30:
    Then the total cost for timestamp "2025-11-04 17:30" is 0.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 17:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 17:30" is 0.0 MW
    # Timestamp 18:30:
    Then the total cost for timestamp "2025-11-04 18:30" is 0.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 18:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 18:30" is 0.0 MW
    # Timestamp 19:30:
    Then the total cost for timestamp "2025-11-04 19:30" is 0.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 19:30" is 0.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 19:30" is 0.0 MW
    # Timestamp 20:30: 10 (activation) +  50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 20:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 20:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 20:30" is 3000.0 MW
    # Timestamp 21:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 21:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 21:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 21:30" is 3000.0 MW
    # Timestamp 22:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 22:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 22:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 22:30" is 3000.0 MW
    # Timestamp 23:30: 10 (activation) + 50 * 3000 MW (variation) = 150010
    Then the total cost for timestamp "2025-11-04 23:30" is 150010.0
    Then the preventive power of generator "BBE1AA1 _generator" at timestamp "2025-11-04 23:30" is 3000.0 MW
    Then the preventive power of load "FFR1AA1 _load" at timestamp "2025-11-04 23:30" is 3000.0 MW
    Then the total cost for all timestamps is 2005169.0

  @fast @rao @ac @preventive-only @loopflow @max-min-margin @linear
  Scenario: 8.1.1.10: MIP range action optimization respects loopflows
  Duplicate of 2.2.1.8.2.
    Given network file is "common/network_12nodes.uct"
    Given crac file is "common/crac_2_2_1_8_1.json"
    Given loopflow glsk file is "common/glsk_lots_of_lf_12nodes.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_mw_dc_lf_false_3_100_mip_linear.json"
    When I launch loopflow rao with default loopflow limit as 9.0 percent of pmax
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used in preventive
    Then the worst margin is 183.0 MW
    Then the margin on cnec "FFR1AA1  FFR2AA1  1 - preventive" after PRA should be 183.0 MW
    Then the tap of PstRangeAction "PRA_PST_BE" should be -5 in preventive

  @fast @rao @ac @preventive-only @search-tree-rao @max-min-margin @linear
  Scenario: 8.1.1.11: MIP with slightly different aligned PSTs
  Duplicate of 2.2.1.8.3.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/network_16nodes_aligned_psts.uct"
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_1_pst_range_actions/cbcora_2_2_1_8_3_CBCORA_alignedPsts.xml"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_ampere_mip_linear.json"
    When I launch rao at "2019-01-08 12:00"
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the worst margin is 506.07 A
    Then the margin on cnec "fr4_de1_N_opp - preventive" after PRA should be 2844.95 A
    Then 2 remedial actions are used in preventive
    Then the tap of PstRangeAction "pst_be" should be -1 in preventive
    Then the tap of PstRangeAction "pst_fr" should be -1 in preventive
    Then the margin on cnec "fr4_de1_N - preventive" after PRA should be 1155.05 A

  @fast @rao @dc @preventive-only @mnec @max-min-margin @linear
  Scenario: 8.1.1.12: margin on MNEC should stay positive (initial margin > 50MW)
  Duplicate of 5.2.1.2.
    Given network file is "common/network_12nodes.uct" for CORE CC
    Given crac file is "5_special_features/5_2_mnec/crac_mnec_linearRao_1_2.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the tap of PstRangeAction "PRA_PST_BE" should be -9 in preventive
    Then PST "BBE2AA1  BBE3AA1  1" in network file with PRA is on tap -9
    Then the worst margin is 199.0 MW on cnec "FFR1AA1  FFR2AA1  1 - preventive"
    Then the initial flow on cnec "NNL2AA1  NNL3AA1  1 - preventive" should be 833.3 MW on side 1
    Then the flow on cnec "NNL2AA1  NNL3AA1  1 - preventive" after PRA should be 898.0 MW on side 1
    Then the margin on cnec "NNL2AA1  NNL3AA1  1 - preventive" after PRA should be 1.4 MW

  @fast @rao @dc @preventive-only @mnec @max-min-margin @linear
  Scenario: 8.1.1.13: margin on MNEC should stay above initial value -50 MW [1] (initial margin < 0MW)
  Duplicate of 5.2.1.3.
    Given network file is "common/network_12nodes.uct" for CORE CC
    Given crac file is "5_special_features/5_2_mnec/crac_mnec_linearRao_1_3.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the tap of PstRangeAction "PRA_PST_BE" should be -7 in preventive
    Then PST "BBE2AA1  BBE3AA1  1" in network file with PRA is on tap -7
    Then the worst margin is 192.0 MW on cnec "FFR1AA1  FFR2AA1  1 - preventive"
    Then the initial flow on cnec "NNL2AA1  NNL3AA1  1 - preventive" should be 833.3 MW on side 1
    Then the flow on cnec "NNL2AA1  NNL3AA1  1 - preventive" after PRA should be 884.1 MW on side 1
    Then the margin on cnec "NNL2AA1  NNL3AA1  1 - preventive" after PRA should be -84.0 MW

  @fast @rao @dc @preventive-only @mnec @max-min-margin @linear
  Scenario: 8.1.1.14: margin on MNEC should stay above initial value -50 MW [2] (50MW > initial margin > 0MW)
  Duplicate of 5.2.1.4.
    Given network file is "common/network_12nodes.uct" for CORE CC
    Given crac file is "5_special_features/5_2_mnec/crac_mnec_linearRao_1_4.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the tap of PstRangeAction "PRA_PST_BE" should be -7 in preventive
    Then PST "BBE2AA1  BBE3AA1  1" in network file with PRA is on tap -7
    Then the worst margin is 192.0 MW on cnec "FFR1AA1  FFR2AA1  1 - preventive"
    Then the initial flow on cnec "NNL2AA1  NNL3AA1  1 - preventive" should be 833.3 MW on side 1
    Then the flow on cnec "NNL2AA1  NNL3AA1  1 - preventive" after PRA should be 884.1 MW on side 1
    Then the margin on cnec "NNL2AA1  NNL3AA1  1 - preventive" after PRA should be -34.0 MW

  @fast @rao @preventive-only @multi-curative @max-min-margin @linear
  Scenario: 8.1.1.15: Limit elementary actions with PSTs and 3 curative instants
  Duplicate of 2.6.4.4. The LinearRAO optimizes all instants at once so PST is only moved at curative 3.
  CNECs' bounds were updated and preventive and outage CNECs removed.
    Given network file is "2_remedial_actions/2_6_ra_usage_limits/network_small_2p_open_twin_lines.uct"
    Given crac file is "8_linear_rao/small-crac-with-max-elementary-actions-pst-3-curative-instants.json"
    Given configuration file is "8_linear_rao/rao_parameters_dc_discrete_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then 1 remedial actions are used after "co1_fr1_fr3_1" at "curative1"
    Then the remedial action "pst_be" is used after "co1_fr1_fr3_1" at "curative1"
    Then the tap of PstRangeAction "pst_be" should be -1 after "co1_fr1_fr3_1" at "curative1"
    Then 1 remedial actions are used after "co1_fr1_fr3_1" at "curative2"
    Then the remedial action "pst_be" is used after "co1_fr1_fr3_1" at "curative2"
    Then the tap of PstRangeAction "pst_be" should be -3 after "co1_fr1_fr3_1" at "curative2"
    Then 1 remedial actions are used after "co1_fr1_fr3_1" at "curative3"
    Then the remedial action "pst_be" is used after "co1_fr1_fr3_1" at "curative3"
    Then the tap of PstRangeAction "pst_be" should be -7 after "co1_fr1_fr3_1" at "curative3"

  @fast @rao @dc @preventive-only @hvdc @max-min-margin @linear
  Scenario: 8.1.1.16: HVDC range action with one preventive CNEC
  Duplicate of 2.2.2.1.1.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_1.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1419 MW in preventive
    Then the worst margin is 400 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 400 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin @linear
  Scenario: 8.1.1.17: HVDC range action with two preventive CNECs
  Duplicate of 2.2.2.1.2.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_2.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 2007 MW in preventive
    Then the worst margin is 191 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 191 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 191 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin @linear
  Scenario: 8.1.1.18: HVDC range action with PST range action and two preventive CNECs
  Duplicate of 2.2.2.1.3.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_3.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 810 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 14 in preventive
    Then the worst margin is 186 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 186 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 201 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin @linear
  Scenario: 8.1.1.19: HVDC range action with outage CNEC
  Duplicate of 2.2.2.1.4.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_4.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 914 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 13 in preventive
    Then the worst margin is 176.82 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 176.82 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - outage" after PRA should be 201 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 201 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 237 MW

  @fast @rao @dc @contingency-scenarios @hvdc @max-min-margin @linear
  Scenario: 8.1.1.20: HVDC range action with one curative perimeter
  Duplicate of 2.2.2.1.5. Curative set-point went from 1385 to 1236 because limiting element is preventive.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_5.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1233 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 9 in preventive
    Then the setpoint of RangeAction "CRA_HVDC" should be 1236 MW after "co1_be1_fr5" at "curative"
    Then the worst margin is 196 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 196 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - outage" after PRA should be 200 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 200.3 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 346 MW

  @fast @rao @dc @contingency-scenarios @hvdc @max-min-margin @linear
  Scenario: 8.1.1.21: HVDC range action with two curative perimeters and negative initial flow
  Duplicate of 2.2.2.1.6. Limiting element is outage so set-point after co2_be1fr5_be4fr5 went from 2000 to 1954.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_6.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be 1651 MW in preventive
    Then the tap of PstRangeAction "PST_PRA_PST_be_BBE2AA11 BBE3AA11 1" should be 3 in preventive
    Then the setpoint of RangeAction "CRA_HVDC" should be 1652 MW after "co1_be1_fr5" at "curative"
    Then the setpoint of RangeAction "CRA_HVDC" should be 1954 MW after "co2_be1fr5_be4fr5" at "curative"
    Then the worst margin is 141.29 MW
    Then the margin on cnec "be1_be2_n - BBE1AA11->BBE2AA11 - preventive" after PRA should be 143.28 MW
    Then the margin on cnec "nl2_be3_co2 - NNL2AA11->BBE3AA11  - co2_be1fr5_be4fr5 - outage" after PRA should be 141 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - outage" after PRA should be 142 MW
    Then the margin on cnec "nl2_be3_co2 - NNL2AA11->BBE3AA11  - co2_be1fr5_be4fr5 - curative" after CRA should be 141.3 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 141.8 MW
    Then the margin on cnec "be1_fr5_n - BBE1AA11->FFR5AA11 - preventive" after PRA should be 314 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin @linear
  Scenario: 8.1.1.22: HVDC with a negative optimal setpoint
  Duplicate of 2.2.2.1.7.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_7.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be -309 MW in preventive
    Then the worst margin is 50 MW
    Then the margin on cnec "de2_de3_n - DDE2AA11->DDE3AA11 - preventive" after PRA should be 50 MW

  @fast @rao @dc @contingency-scenarios @hvdc @max-min-margin @linear
  Scenario: 8.1.1.23: HVDC and PST filtering
  Duplicate of 2.2.2.1.8.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_8.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "CRA_HVDC" should be 1419 MW after "co1_be1_fr5" at "curative"
    Then the worst margin is 300 MW
    Then the margin on cnec "be4_fr5_co1 - BBE4AA11->FFR5AA11  - co1_be1_fr5 - curative" after CRA should be 300 MW

  @fast @rao @dc @preventive-only @hvdc @max-min-margin @linear
  Scenario: 8.1.1.24: HVDC inverted in CRAC file
  Duplicate of 2.2.2.1.9.
    Given network file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/network_16nodes_with_hvdc.xiidm" for CORE CC
    Given crac file is "2_remedial_actions/2_2_range_actions_optimisation/2_2_2_hvdc_range_actions/crac_2_2_2_1_9.json"
    Given configuration file is "8_linear_rao/rao_parameters_max_margin_megawatt_dc_linear.json"
    When I launch rao
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the setpoint of RangeAction "PRA_HVDC" should be -309 MW in preventive
    Then the worst margin is 50 MW
    Then the margin on cnec "de2_de3_n - DDE2AA11->DDE3AA11 - preventive" after PRA should be 50 MW