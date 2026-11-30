# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 0.2.1.2: Export the selected tap for a range RA in the basic output file
  This feature covers the export of the setpoint of a range RA in the RaoResult. It checks that the
  tap selected for a PST range action by the RAO is exported.

  @fast @rao  @ac @preventive-only @secure-flow @linear
  Scenario: 0.2.1.2.1
    Given network file is "common/network_12nodes.uct"
    Given crac file is "common/crac_2_2_1_1_1.json"
    Given configuration file is "common/rao_parameters_pos_margin_ampere.json"
    Then I launch rao
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the tap of PstRangeAction "PRA_PST_BE" should be 15 in preventive