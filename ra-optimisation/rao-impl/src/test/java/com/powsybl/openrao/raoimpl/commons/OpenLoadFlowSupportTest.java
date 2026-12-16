/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.action.AreaInterchangeTargetAction;
import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.action.HvdcActionBuilder;
import com.powsybl.action.LoadActionBuilder;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.RatioTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionActionBuilder;
import com.powsybl.action.StaticVarCompensatorActionBuilder;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import com.powsybl.openrao.sensitivityanalysis.SensitivityProviderSupport;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class OpenLoadFlowSupportTest {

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
        SensitivityProviderSupport support = SensitivityProviderSupport.find(OPEN_LOAD_FLOW);
        assertInstanceOf(OpenLoadFlowSupport.class, support);
        assertTrue(support.usesActionPool(createParameters(true, true)));
        assertFalse(support.usesActionPool(createParameters(true, false)));
        assertFalse(support.usesActionPool(createParameters(false, true)));
        assertFalse(support.usesActionPool(new SensitivityAnalysisParameters()));
        assertFalse(SensitivityProviderSupport.find("AnotherProvider").usesActionPool(createParameters(true, true)));
    }

    @Test
    void testActionsOpenLoadFlowCanSimulate() {
        LoadFlowParameters dc = new LoadFlowParameters().setDc(true).setHvdcAcEmulation(true);
        LoadFlowParameters dcWithoutAcEmulation = new LoadFlowParameters().setDc(true).setHvdcAcEmulation(false);
        LoadFlowParameters ac = new LoadFlowParameters().setDc(false);
        SensitivityProviderSupport support = new OpenLoadFlowSupport();

        Action pstTap = new PhaseTapChangerTapPositionAction("pst", "transformer", false, 3);
        Action terminals = new TerminalsConnectionAction("line", "line", true);
        Action switchAction = new SwitchAction("switch", "switch", true);
        Action generator = new GeneratorActionBuilder().withId("gen").withGeneratorId("gen").withActivePowerRelativeValue(false).withActivePowerValue(100.).build();
        Action load = new LoadActionBuilder().withId("load").withLoadId("load").withRelativeValue(false).withActivePowerValue(100.).build();
        Action ratioTap = new RatioTapChangerTapPositionAction("rtc", "transformer", false, 3);
        Action shunt = new ShuntCompensatorPositionActionBuilder().withId("shunt").withShuntCompensatorId("shunt").withSectionCount(2).build();
        Action area = new AreaInterchangeTargetAction("area", "area", 100.);
        Action hvdcSetpoint = new HvdcActionBuilder().withId("hvdc1").withHvdcId("hvdc").withActivePowerSetpoint(100.).build();
        Action hvdcDisableAcEmulation = new HvdcActionBuilder().withId("hvdc2").withHvdcId("hvdc").withAcEmulationEnabled(false).build();
        Action hvdcEnableAcEmulation = new HvdcActionBuilder().withId("hvdc3").withHvdcId("hvdc").withAcEmulationEnabled(true).build();
        Action hvdcNoEffect = new HvdcActionBuilder().withId("hvdc4").withHvdcId("hvdc").withDroop(100.).build();
        Action svc = new StaticVarCompensatorActionBuilder().withId("svc").withStaticVarCompensatorId("svc").withVoltageSetpoint(400.).build();

        // always supported (injections included: in DC with distributed slack, OpenLoadFlow distributes the slack
        // they induce), as the HVDC set-point, which is an injection change
        for (Action action : List.of(pstTap, terminals, switchAction, generator, load, hvdcSetpoint)) {
            for (LoadFlowParameters parameters : List.of(dc, dcWithoutAcEmulation, ac)) {
                assertTrue(support.canSimulate(action, parameters), action.getId());
            }
        }
        // deactivation of the AC emulation: not in DC when the load flow models the AC emulation
        assertTrue(support.canSimulate(hvdcDisableAcEmulation, ac));
        assertFalse(support.canSimulate(hvdcDisableAcEmulation, dc));
        assertTrue(support.canSimulate(hvdcDisableAcEmulation, dcWithoutAcEmulation));
        // shunt: only in AC
        assertTrue(support.canSimulate(shunt, ac));
        assertFalse(support.canSimulate(shunt, dc));
        // never supported
        for (Action action : List.of(ratioTap, area, hvdcEnableAcEmulation, hvdcNoEffect, svc)) {
            assertFalse(support.canSimulate(action, dc), action.getId());
            assertFalse(support.canSimulate(action, ac), action.getId());
        }
    }

    @Test
    void testNoScopeWhenTheCacheIsNotUsed() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        SensitivityAnalysisParameters parameters = createParameters(true, false);
        try (SensitivityProviderSupport.Run ignored = new OpenLoadFlowSupport().prepare(network, parameters)) {
            assertNull(getScope(parameters));
        }
    }

    @Test
    void testAnalysesRunAtTheSameTimeOnTheSameNetworkHaveDifferentScopes() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Network otherNetwork = NetworkImportsUtil.import12NodesNetwork();
        OpenLoadFlowSupport cache = new OpenLoadFlowSupport();
        SensitivityAnalysisParameters parameters1 = createParameters(true, true);
        SensitivityAnalysisParameters parameters2 = createParameters(true, true);
        SensitivityAnalysisParameters parameters3 = createParameters(true, true);
        SensitivityAnalysisParameters parametersOfOtherNetwork = createParameters(true, true);

        try (SensitivityProviderSupport.Run run1 = cache.prepare(network, parameters1)) {
            try (SensitivityProviderSupport.Run run2 = cache.prepare(network, parameters2);
                 SensitivityProviderSupport.Run runOnOtherNetwork = cache.prepare(otherNetwork, parametersOfOtherNetwork)) {
                assertEquals("open-rao-0", getScope(parameters1));
                assertEquals("open-rao-1", getScope(parameters2));
                // the scopes are per network
                assertEquals("open-rao-0", getScope(parametersOfOtherNetwork));
            }
            // the scope of an analysis which is over is taken again: the next analysis finds its cache entry
            try (SensitivityProviderSupport.Run run3 = cache.prepare(network, parameters3)) {
                assertEquals("open-rao-1", getScope(parameters3));
            }
        }
        try (SensitivityProviderSupport.Run run = cache.prepare(network, parameters3)) {
            assertEquals("open-rao-0", getScope(parameters3));
        }
    }
}
