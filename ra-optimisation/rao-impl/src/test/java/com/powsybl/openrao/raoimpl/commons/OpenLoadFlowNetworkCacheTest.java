/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.Network;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import com.powsybl.openrao.sensitivityanalysis.SensitivityRunCustomizer;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class OpenLoadFlowNetworkCacheTest {

    private static final String OPEN_LOAD_FLOW = "OpenLoadFlow";

    private static SensitivityAnalysisParameters createParameters(boolean dc, boolean networkCacheEnabled) {
        SensitivityAnalysisParameters parameters = new SensitivityAnalysisParameters();
        parameters.getLoadFlowParameters().setDc(dc);
        OpenLoadFlowParameters.create(parameters.getLoadFlowParameters()).setNetworkCacheEnabled(networkCacheEnabled);
        return parameters;
    }

    private static String getScope(SensitivityAnalysisParameters parameters) {
        return parameters.getLoadFlowParameters().getExtension(OpenLoadFlowParameters.class).getNetworkCacheScope();
    }

    @Test
    void testCacheIsOnlyUsedByDcAnalysesOfOpenLoadFlowWhenEnabled() {
        // found as a service: the sensitivity analysis module does not know OpenLoadFlow
        SensitivityRunCustomizer customizer = SensitivityRunCustomizer.findAll();
        assertTrue(customizer.usesActionPool(OPEN_LOAD_FLOW, createParameters(true, true)));
        assertFalse(customizer.usesActionPool(OPEN_LOAD_FLOW, createParameters(true, false)));
        assertFalse(customizer.usesActionPool(OPEN_LOAD_FLOW, createParameters(false, true)));
        assertFalse(customizer.usesActionPool("AnotherProvider", createParameters(true, true)));
        assertFalse(customizer.usesActionPool(OPEN_LOAD_FLOW, new SensitivityAnalysisParameters()));
    }

    @Test
    void testNoScopeWhenTheCacheIsNotUsed() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        SensitivityAnalysisParameters parameters = createParameters(true, false);
        try (SensitivityRunCustomizer.Run ignored = new OpenLoadFlowNetworkCache().prepare(network, OPEN_LOAD_FLOW, parameters)) {
            assertNull(getScope(parameters));
        }
    }

    @Test
    void testAnalysesRunAtTheSameTimeOnTheSameNetworkHaveDifferentScopes() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Network otherNetwork = NetworkImportsUtil.import12NodesNetwork();
        OpenLoadFlowNetworkCache cache = new OpenLoadFlowNetworkCache();
        SensitivityAnalysisParameters parameters1 = createParameters(true, true);
        SensitivityAnalysisParameters parameters2 = createParameters(true, true);
        SensitivityAnalysisParameters parameters3 = createParameters(true, true);
        SensitivityAnalysisParameters parametersOfOtherNetwork = createParameters(true, true);

        try (SensitivityRunCustomizer.Run run1 = cache.prepare(network, OPEN_LOAD_FLOW, parameters1)) {
            try (SensitivityRunCustomizer.Run run2 = cache.prepare(network, OPEN_LOAD_FLOW, parameters2);
                 SensitivityRunCustomizer.Run runOnOtherNetwork = cache.prepare(otherNetwork, OPEN_LOAD_FLOW, parametersOfOtherNetwork)) {
                assertEquals("open-rao-0", getScope(parameters1));
                assertEquals("open-rao-1", getScope(parameters2));
                // the scopes are per network
                assertEquals("open-rao-0", getScope(parametersOfOtherNetwork));
            }
            // the scope of an analysis which is over is taken again: the next analysis finds its cache entry
            try (SensitivityRunCustomizer.Run run3 = cache.prepare(network, OPEN_LOAD_FLOW, parameters3)) {
                assertEquals("open-rao-1", getScope(parameters3));
            }
        }
        try (SensitivityRunCustomizer.Run run = cache.prepare(network, OPEN_LOAD_FLOW, parameters3)) {
            assertEquals("open-rao-0", getScope(parameters3));
        }
    }
}
