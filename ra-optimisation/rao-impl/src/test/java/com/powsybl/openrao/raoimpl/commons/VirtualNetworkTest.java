/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.networkaction.ActionType;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the logical state of the network gives the same answers as the network itself, the remedial actions
 * being applied on both.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class VirtualNetworkTest {

    private static final String PST_ID = "BBE2AA1  BBE3AA1  1";
    private static final String GENERATOR_ID = "FFR1AA1 _generator";
    private static final String LINE_ID = "FFR1AA1  FFR2AA1  1";

    private Network network;
    private Crac crac;
    private PstRangeAction pstRangeAction;
    private NetworkAction tapAction;
    private NetworkAction outOfRangeTapAction;
    private NetworkAction generatorAction;
    private NetworkAction openLineAction;
    private NetworkAction closeLineAction;
    private List<NetworkAction> networkActions;
    private VirtualNetwork state;

    @BeforeEach
    void setUp() {
        network = NetworkImportsUtil.import12NodesNetwork();
        crac = CracFactory.findDefault().create("crac");
        crac.newInstant("preventive", InstantKind.PREVENTIVE);

        PhaseTapChanger phaseTapChanger = network.getTwoWindingsTransformer(PST_ID).getPhaseTapChanger();
        Map<Integer, Double> tapToAngle = new HashMap<>();
        phaseTapChanger.getAllSteps().forEach((tap, step) -> tapToAngle.put(tap, step.getAlpha()));
        pstRangeAction = crac.newPstRangeAction()
            .withId("pst-range-action")
            .withNetworkElement(PST_ID)
            .withInitialTap(phaseTapChanger.getTapPosition())
            .withTapToAngleConversionMap(tapToAngle)
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        tapAction = crac.newNetworkAction().withId("tap")
            .newPhaseTapChangerTapPositionAction().withNetworkElement(PST_ID).withTapPosition(5).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        outOfRangeTapAction = crac.newNetworkAction().withId("out-of-range-tap")
            .newPhaseTapChangerTapPositionAction().withNetworkElement(PST_ID).withTapPosition(50).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        generatorAction = crac.newNetworkAction().withId("generator")
            .newGeneratorAction().withNetworkElement(GENERATOR_ID).withActivePowerValue(250.).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        openLineAction = crac.newNetworkAction().withId("open-line")
            .newTerminalsConnectionAction().withNetworkElement(LINE_ID).withActionType(ActionType.OPEN).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        closeLineAction = crac.newNetworkAction().withId("close-line")
            .newTerminalsConnectionAction().withNetworkElement(LINE_ID).withActionType(ActionType.CLOSE).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        networkActions = List.of(tapAction, outOfRangeTapAction, generatorAction, openLineAction, closeLineAction);

        // the state is built on a network which is never modified; the remedial actions are applied on another one,
        // to compare what the state says with what a network on which they are applied says
        Network referenceNetwork = NetworkImportsUtil.import12NodesNetwork();
        state = VirtualNetwork.of(referenceNetwork, crac);
    }

    private void assertConsistentWithNetwork() {
        for (NetworkAction networkAction : networkActions) {
            assertEquals(networkAction.hasImpactOnNetwork(network), state.hasImpact(networkAction), "impact of " + networkAction.getId());
            assertEquals(networkAction.canBeApplied(network), state.canBeApplied(networkAction), "applicability of " + networkAction.getId());
        }
        assertEquals(pstRangeAction.getCurrentSetpoint(network), state.getSetpoint(pstRangeAction), 1e-6);
    }

    private void apply(NetworkAction networkAction) {
        networkAction.apply(network);
        state = state.withNetworkActions(List.of(networkAction));
    }

    @Test
    void testInitialState() {
        assertTrue(state.hasImpact(tapAction));
        assertFalse(state.canBeApplied(outOfRangeTapAction));
        assertTrue(state.hasImpact(generatorAction));
        assertTrue(state.hasImpact(openLineAction));
        assertFalse(state.hasImpact(closeLineAction));
        assertConsistentWithNetwork();
    }

    @Test
    void testNetworkActionsAppliedOneAfterTheOther() {
        for (NetworkAction networkAction : networkActions) {
            apply(networkAction);
            assertConsistentWithNetwork();
        }
        // the line has been opened then closed again, the tap and the generator have been modified
        assertFalse(state.hasImpact(tapAction));
        assertFalse(state.hasImpact(generatorAction));
        assertFalse(state.hasImpact(closeLineAction));
    }

    @Test
    void testNetworkActionUpdatesTheSetpointOfTheRangeActionOnTheSameElement() {
        apply(tapAction);
        assertEquals(pstRangeAction.convertTapToAngle(5), state.getSetpoint(pstRangeAction), 1e-6);
        assertConsistentWithNetwork();
    }

    @Test
    void testRangeActionUpdatesTheImpactOfTheNetworkActionOnTheSameElement() {
        double setpoint = pstRangeAction.convertTapToAngle(5);
        pstRangeAction.apply(network, setpoint);
        state = state.withSetpoints(Map.of(pstRangeAction, setpoint));
        assertFalse(state.hasImpact(tapAction));
        assertConsistentWithNetwork();
    }

    @Test
    void testActionsToSimulateAreWhatDiffersFromTheBaseNetwork() {
        assertTrue(state.toActions().isEmpty());
        double initialSetpoint = state.getSetpoint(pstRangeAction);

        VirtualNetwork withTap = state.withNetworkActions(List.of(tapAction));
        assertEquals(1, withTap.toActions().size());
        PhaseTapChangerTapPositionAction action = (PhaseTapChangerTapPositionAction) withTap.toActions().get(0);
        assertEquals(PST_ID, action.getTransformerId());
        assertEquals(5, action.getTapPosition());
        assertFalse(action.isRelativeValue());

        // a network action which cannot be applied changes nothing
        assertTrue(state.withNetworkActions(List.of(outOfRangeTapAction)).toActions().isEmpty());

        // back to the value of the base network: nothing differs any more
        assertTrue(withTap.withSetpoints(Map.of(pstRangeAction, initialSetpoint)).toActions().isEmpty());
    }

    @Test
    void testStateBuiltWithoutCrac() {
        // the state of the network elements is read in the network: no CRAC is needed to know them
        VirtualNetwork stateWithoutCrac = VirtualNetwork.of(NetworkImportsUtil.import12NodesNetwork());
        assertTrue(stateWithoutCrac.hasImpact(tapAction));
        assertFalse(stateWithoutCrac.canBeApplied(outOfRangeTapAction));
        VirtualNetwork newState = stateWithoutCrac.withNetworkActions(Set.of(tapAction));
        assertEquals(1, newState.toActions().size());
        assertFalse(newState.hasImpact(tapAction));
    }
}
