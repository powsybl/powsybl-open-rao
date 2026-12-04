# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 1.3.5: Dynamic of range actions available in several instants
  This feature covers RAO computation with multiple range actions defined for several instants in the CRAC.

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.1: Preventive and curative PST RA, with same taps in both states
    Given network file is "common/network_16nodes.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/crac_1_3_5_1.json"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "UNSECURED"
    Then the worst margin is -582 A
    Then the margin on cnec "FFR2AA1  FFR3AA1  2 - co1_fr2_fr3_1 - curative" after CRA should be -582 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be -87 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 236 A
    Then the tap of PstRangeAction "pst_fr" should be 5 in preventive
    Then the tap of PstRangeAction "pst_be" should be -16 in preventive
    Then the tap of PstRangeAction "pst_fr" should be 15 after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be" should be -16 after "co1_fr2_fr3_1" at "curative"
    Then the value of the objective function after CRA should be 582

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.2: Preventive and curative PST RA, with different taps in each state
    Given network file is "common/network_16nodes.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/crac_1_3_5_2.json"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 71 A
    Then the margin on cnec "FFR2AA1  FFR3AA1  2 - co1_fr2_fr3_1 - curative" after CRA should be 71 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 370 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 777 A
    Then the margin on cnec "FFR3AA1  FFR5AA1  1 - co1_fr2_fr3_1 - curative" after CRA should be 786 A
    Then the margin on cnec "FFR3AA1  FFR5AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 1196 A
    Then the remedial action "open_fr1_fr2" is used in preventive
    Then the remedial action "open_fr1_fr3" is used in preventive
    Then the remedial action "close_fr1_fr5" is used after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_fr" should be -16 in preventive
    Then the tap of PstRangeAction "pst_fr" should be 16 after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be" should be 0 in preventive
    Then the tap of PstRangeAction "pst_be" should be -16 after "co1_fr2_fr3_1" at "curative"
    Then the value of the objective function after CRA should be -71

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.3: Preventive and curative PST RA, with an activation in the curative state limited by a RELATIVE_DYNAMIC range
    Given network file is "common/network_16nodes.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/crac_1_3_5_3.json"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "UNSECURED"
    Then the worst margin is -99 A
    Then the margin on cnec "FFR2AA1  FFR3AA1  2 - co1_fr2_fr3_1 - curative" after CRA should be -99 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 104 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 525 A
    Then the margin on cnec "FFR3AA1  FFR5AA1  1 - co1_fr2_fr3_1 - curative" after CRA should be 813 A
    Then the margin on cnec "FFR3AA1  FFR5AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 1183 A
    Then the remedial action "open_fr1_fr2" is used in preventive
    Then the remedial action "close_fr1_fr5" is used after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_fr" should be -5 in preventive
    Then the tap of PstRangeAction "pst_fr" should be 5 after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be" should be 0 in preventive
    Then the tap of PstRangeAction "pst_be" should be -16 after "co1_fr2_fr3_1" at "curative"
    Then the value of the objective function after CRA should be 99

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.4: Duplicated RA on the same PST, one being a PRA and the other one being a CRA
    Given network file is "common/network_16nodes.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/crac_1_3_5_4.json"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "UNSECURED"
    Then the worst margin is -47 A
    Then the margin on cnec "FFR2AA1  FFR3AA1  2 - co1_fr2_fr3_1 - curative" after CRA should be -47 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - preventive" after PRA should be 149 A
    Then the margin on cnec "FFR2AA1  DDE3AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 575 A
    Then the margin on cnec "FFR3AA1  FFR5AA1  1 - co1_fr2_fr3_1 - curative" after CRA should be 774 A
    Then the margin on cnec "FFR3AA1  FFR5AA1  1 - co1_fr2_fr3_1 - outage" after PRA should be 1179 A
    Then the remedial action "open_fr1_fr2" is used in preventive
    Then the remedial action "close_fr1_fr5" is used after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_fr_pra" should be -7 in preventive
    Then the tap of PstRangeAction "pst_fr_cra" should be 1 after "co1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pst_be" should be 0 in preventive
    Then the tap of PstRangeAction "pst_be" should be -16 after "co1_fr2_fr3_1" at "curative"
    Then the value of the objective function after CRA should be 47

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.5: Preventive and curative optimization with absolute limit on curative PST
    Given network file is "common/network_12nodes_for_curative.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/12nodes_onePreventiveAndCurativePst_relativeLimit.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao at "2019-01-08 00:30"
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the worst margin is 2207 A
    Then the margin on cnec "CnecCurativeDir - curative" after CRA should be 2207 A
    # With global linear RAO, PST is moved to tap 14 straight from preventive optimization
    Then the tap of PstRangeAction "SelectTapPSTPrev" should be 14 in preventive
    Then the tap of PstRangeAction "SelectTapPSTCur" should be 14 after "Contingency" at "curative"
    Then the value of the objective function after CRA should be -2207

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.6: Preventive and curative optimization with relative limit on curative PST
    Given network file is "common/network_12nodes_for_curative.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/12nodes_onePreventiveAndCurativePst_absoluteLimit.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao at "2019-01-08 00:30"
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the worst margin is 2192 A
    Then the margin on cnec "CnecCurativeDir - curative" after CRA should be 2191 A
    # Limiting margin is curative so the linear RAO does not try to maximize the preventive margin, hence 6 instead of 12
    Then the tap of PstRangeAction "SelectTapPSTPrev" should be 6 in preventive
    Then the tap of PstRangeAction "SelectTapPSTCur" should be 14 after "Contingency" at "curative"

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.7: Preventive and curative optimization with wrong absolute limit on curative PST
  PST can be activated in preventive on range [-16, 16] and in curative in restricted range [-10, 10].
  Before global linear RAO, PST was moved to tap 12 to optimize the worst preventive margin, leading the
  CRA to be out-of-range and thus filtered out for a global worst margin of -2177 A.
  With the global linear RAO, the [-10, 10] range is enforced during the one-shot optimization, and tap 5 is enough not
  to make a preventive/outage CNEC limiting. The new worst margin that now respects the constraints is -2158 A.
    Given network file is "common/network_12nodes_for_curative.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/12nodes_onePreventiveAndCurativePst_absoluteLimitError.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao at "2019-01-08 00:30"
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the worst margin is 2158 A
    Then the margin on cnec "CnecCurativeDir - curative" after CRA should be 2158 A
    Then the tap of PstRangeAction "SelectTapPSTPrev" should be 5 in preventive
    Then the tap of PstRangeAction "SelectTapPSTCur" should be 10 after "Contingency" at "curative"
    Then the value of the objective function after CRA should be -2158

  @fast @crac
  Scenario: 1.3.5.8: PST filtering
    Given network file is "common/network_12nodes_for_curative.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/12nodes_oneCorrectPreventivePst.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I import crac at "2019-01-08 12:00"
    Then it should have 2 range actions
    Then range action "SelectTapPSTPrev" should have 1 ranges
    Then range action "SelectTapPSTPrevWrongRange" should have 0 ranges

  @fast @rao @ac @preventive-only @max-min-margin
  Scenario: 1.3.5.9: Preventive optimization after PST filtering
    Given network file is "common/network_12nodes_for_curative.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/12nodes_oneCorrectPreventivePst.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao at "2019-01-08 00:30"
    Then the execution details should be "RAO went through global linear optimization."
    Then its security status should be "SECURED"
    Then the worst margin is 2487 A
    Then the margin on cnec "CnecPreventiveDir - preventive" after PRA should be 2487 A
    Then the tap of PstRangeAction "SelectTapPSTPrev" should be 12 in preventive
    Then the value of the objective function after CRA should be -2487

  @fast @rao @ac @contingency-scenarios @max-min-margin
  Scenario: 1.3.5.10: CBCORA, CRA and PRA on same PSTs (as done in CORE CC data)
    Given network file is "common/network_16nodes_with_different_imax.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/cbcora_1_3_5_10.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere.json"
    When I launch rao at "2019-01-08 12:00"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then 2 remedial actions are used in preventive
    Then the tap of PstRangeAction "pra_pst_fr" should be -15 in preventive
    Then the tap of PstRangeAction "pra_pst_be" should be 13 in preventive
    Then the tap of PstRangeAction "cra_pst_fr" should be -15 in preventive
    Then the tap of PstRangeAction "cra_pst_be" should be 13 in preventive
    Then 2 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    # only one PST count as activated, as the other one didn't change its tap
    Then the remedial action "open_fr1_fr3" is used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "cra_pst_fr" should be -15 after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "cra_pst_be" should be 15 after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pra_pst_fr" should be -15 after "CO1_fr2_fr3_1" at "curative"
    # Then the tap of PstRangeAction "pra_pst_be" should be 15 after "CO1_fr2_fr3_1" at "curative"
    # does not work currently: expected behaviour not clear yet in that case
    Then the worst margin is 992 A

  @fast @rao @ac @second-preventive @max-min-margin
  Scenario: 1.3.5.11: CBCORA, CRA and PRA on same PSTs, with 2P optimisation
    # same results as previous test case, but important to test as RaoResult implementation
    # is not the same with 2d preventive optimisation
    Given network file is "common/network_16nodes_with_different_imax.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/cbcora_1_3_5_10.xml"
    Given configuration file is "common/rao_parameters_max_margin_ampere_second_preventive.json"
    When I launch rao at "2019-01-08 12:00"
    Then 2 remedial actions are used in preventive
    Then the tap of PstRangeAction "pra_pst_fr" should be -14 in preventive
    Then the tap of PstRangeAction "cra_pst_fr" should be -14 in preventive
    Then the tap of PstRangeAction "pra_pst_be" should be 10 in preventive
    Then the tap of PstRangeAction "cra_pst_be" should be 10 in preventive

    Then 2 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    # only one PST count as activated, as the other one didn't change its tap
    Then the remedial action "open_fr1_fr3" is used after "CO1_fr2_fr3_1" at "curative"
    Then the remedial action "cra_pst_fr" is not used after "CO1_fr2_fr3_1" at "curative"
    Then the remedial action "cra_pst_be" is used after "CO1_fr2_fr3_1" at "curative"
    Then the worst margin is 996 A
    Then the execution details should be "Second preventive improved first preventive results"
    Then its security status should be "SECURED"

  @fast @rao @ac @second-preventive @max-min-margin
  Scenario: 1.3.5.11.bis: CBCORA, CRA and PRA on same PSTs, with global 2P optimisation
    # slightly better results thanks to the global 2P optimization
    Given network file is "common/network_16nodes_with_different_imax.uct"
    Given crac file is "1_multi_step_optimisation/1_3_curative/cbcora_1_3_5_10.xml"
    Given configuration file is "1_multi_step_optimisation/1_3_curative/rao_parameters_max_margin_ampere_2p_global.json"
    When I launch rao at "2019-01-08 12:00"
    Then the execution details should be "Second preventive improved first preventive results"
    Then its security status should be "SECURED"
    Then 2 remedial actions are used in preventive
    Then the tap of PstRangeAction "pra_pst_fr" should be -14 in preventive
    Then the tap of PstRangeAction "pra_pst_be" should be 10 in preventive
    Then the tap of PstRangeAction "cra_pst_fr" should be -14 in preventive
    Then the tap of PstRangeAction "cra_pst_be" should be 10 in preventive
    Then 2 remedial actions are used after "CO1_fr2_fr3_1" at "curative"
    # only one PST count as activated, as the other one didn't change its tap
    Then the remedial action "open_fr1_fr3" is used after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "cra_pst_fr" should be -14 after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "cra_pst_be" should be 15 after "CO1_fr2_fr3_1" at "curative"
    Then the tap of PstRangeAction "pra_pst_fr" should be -14 after "CO1_fr2_fr3_1" at "curative"
    # Then the tap of PstRangeAction "pra_pst_be" should be 15 after "CO1_fr2_fr3_1" at "curative"
    # does not work currently: expected behaviour not clear yet in that case
    Then the worst margin is 995 A