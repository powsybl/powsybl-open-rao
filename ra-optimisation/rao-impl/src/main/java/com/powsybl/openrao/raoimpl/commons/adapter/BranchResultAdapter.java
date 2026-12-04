/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons.adapter;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.sensitivityanalysis.NetworkConnectivity;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityResult;

/**
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 */
public interface BranchResultAdapter {

    /**
     * @param networkConnectivity connection of the network elements in the situation on which the sensitivity
     *                            analysis has been run (it is not read in the network)
     */
    FlowResult getResult(SystematicSensitivityResult systematicSensitivityResult, Network network, NetworkConnectivity networkConnectivity);
}
