# Copyright (c) 2024, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 3.1.1: SWE
  This feature covers the objective-function/type SECURE_FLOW.

  @fast @rao @dc @preventive-only @search-tree-rao @secure-flow
  Scenario: 3.1.1.1: SWE
    Given network file is "/home/terriervik/Téléchargements/REN divergences/11/18/02_30/ARTIFACTS/ES_PT/1-InitialState-ScaledBy-3200/InitialState-ScaledBy-3200.xiidm"
    Given crac file is "/home/terriervik/Téléchargements/REN divergences/11/18/02_30/ARTIFACTS/cracEsPt.json"
    Given configuration file is "/home/terriervik/Téléchargements/REN divergences/11/18/02_30/ARTIFACTS/raoParametersES_PT.json"
    When I launch rao
