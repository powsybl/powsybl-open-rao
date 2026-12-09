# Copyright (c) 2026, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: LinearRAO
  This feature gathers tests from other US that meet the conditions to run using the LinearRAO
  engine rather that CASTOR.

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
