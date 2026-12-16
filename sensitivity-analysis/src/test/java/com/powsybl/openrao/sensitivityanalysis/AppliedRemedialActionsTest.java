/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.ActionType;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;
import com.powsybl.openrao.data.crac.impl.utils.CommonCracCreation;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
class AppliedRemedialActionsTest {
    private static final String AUTO_INSTANT_ID = "auto";
    private static final String CURATIVE_INSTANT_ID = "curative";

    private Network network;
    private Crac crac;
    private NetworkAction networkAction;
    private NetworkAction autoNetworkAction;
    private PstRangeAction pstRangeAction;
    private Instant autoInstant;
    private Instant curativeInstant;

    @BeforeEach
    public void setUp() {
        network = NetworkImportsUtil.import12NodesNetwork();
        crac = CommonCracCreation.createWithCurativePstRange();
        autoInstant = crac.getInstant(AUTO_INSTANT_ID);
        curativeInstant = crac.getInstant(CURATIVE_INSTANT_ID);
        pstRangeAction = crac.getPstRangeAction("pst");
        networkAction = crac.newNetworkAction()
                .withId("na-id")
                .newTerminalsConnectionAction().withActionType(ActionType.OPEN).withNetworkElement("BBE2AA1  FFR3AA1  1").add()
                .newOnInstantUsageRule().withInstant(CURATIVE_INSTANT_ID).add()
                .add();
        autoNetworkAction = crac.newNetworkAction()
            .withId("na-auto-id")
            .newTerminalsConnectionAction().withActionType(ActionType.OPEN).withNetworkElement("BBE2AA1  FFR3AA1  1").add()
            .newOnInstantUsageRule().withInstant(AUTO_INSTANT_ID).add()
            .add();
    }

    @Test
    void testAppliedRemedialActionOnOneState() {
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();
        appliedRemedialActions.addAppliedNetworkAction(crac.getState("Contingency FR1 FR3", curativeInstant), networkAction);
        appliedRemedialActions.addAppliedRangeAction(crac.getState("Contingency FR1 FR3", curativeInstant), pstRangeAction, 3.1);

        // check object
        assertFalse(appliedRemedialActions.isEmpty());
        assertEquals(1, appliedRemedialActions.getStatesWithRa().size());
        assertEquals("Contingency FR1 FR3", appliedRemedialActions.getStatesWithRa().iterator().next().getContingency().orElseThrow().getId());

        // remedial actions of the state: they are never applied on the network
        assertEquals(Set.of(networkAction), appliedRemedialActions.getAppliedNetworkActions(crac.getState("Contingency FR1 FR3", curativeInstant)));
        assertEquals(Map.of(pstRangeAction, 3.1), appliedRemedialActions.getAppliedRangeActions(crac.getState("Contingency FR1 FR3", curativeInstant)));
        assertTrue(network.getBranch("BBE2AA1  FFR3AA1  1").getTerminal1().isConnected());
        assertEquals(0, network.getTwoWindingsTransformer("BBE2AA1  BBE3AA1  1").getPhaseTapChanger().getTapPosition(), 0);
    }

    @Test
    void testAppliedRemedialActionOnTwoStates() {
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();
        appliedRemedialActions.addAppliedNetworkAction(crac.getState("Contingency FR1 FR3", curativeInstant), networkAction);
        appliedRemedialActions.addAppliedRangeAction(crac.getState("Contingency FR1 FR2", curativeInstant), pstRangeAction, 3.2);

        assertFalse(appliedRemedialActions.isEmpty());
        assertEquals(2, appliedRemedialActions.getStatesWithRa().size());

        // remedial actions of each state
        assertEquals(Set.of(networkAction), appliedRemedialActions.getAppliedNetworkActions(crac.getState("Contingency FR1 FR3", curativeInstant)));
        assertTrue(appliedRemedialActions.getAppliedRangeActions(crac.getState("Contingency FR1 FR3", curativeInstant)).isEmpty());
        assertTrue(appliedRemedialActions.getAppliedNetworkActions(crac.getState("Contingency FR1 FR2", curativeInstant)).isEmpty());
        assertEquals(Map.of(pstRangeAction, 3.2), appliedRemedialActions.getAppliedRangeActions(crac.getState("Contingency FR1 FR2", curativeInstant)));
    }

    @Test
    void testEmptyAppliedRemedialActions() {
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();

        assertTrue(appliedRemedialActions.isEmpty());
        assertEquals(0, appliedRemedialActions.getStatesWithRa().size());
    }

    @Test
    void testAppliedRangeActionWithSetpointEqualToBaseCase() {
        State state = crac.getState("Contingency FR1 FR2", curativeInstant);
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();
        appliedRemedialActions.addAppliedRangeAction(state, pstRangeAction, 0.0);

        // a remedial action is applied on the state...
        assertFalse(appliedRemedialActions.isEmpty());
        assertEquals(Set.of(state), appliedRemedialActions.getStatesWithRa());
        // ... but it changes nothing on a network whose PST is already at this set-point
        VirtualNetwork baseCase = VirtualNetwork.of(network);
        assertTrue(appliedRemedialActions.applyOn(baseCase, state).toActions().isEmpty());
        // ... and it does on a network whose PST has another set-point
        VirtualNetwork otherTap = baseCase.withSetpoints(Map.of(pstRangeAction, pstRangeAction.convertTapToAngle(3)));
        assertNotEquals(otherTap.toActions(), appliedRemedialActions.applyOn(otherTap, state).toActions());
    }

    @Test
    void testAppliedRemedialActionOnPreventiveState() {
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();
        State state = crac.getPreventiveState();
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> appliedRemedialActions.addAppliedNetworkAction(state, networkAction));
        assertEquals("Sensitivity analysis with applied remedial actions only work with CURATIVE and AUTO remedial actions.", exception.getMessage());
    }

    @Test
    void testCopy() {
        AppliedRemedialActions originalAra = new AppliedRemedialActions();
        originalAra.addAppliedNetworkAction(crac.getState("Contingency FR1 FR3", curativeInstant), networkAction);
        originalAra.addAppliedRangeAction(crac.getState("Contingency FR1 FR2", curativeInstant), pstRangeAction, 3.2);

        // make a copy
        AppliedRemedialActions copyAra = originalAra.copy();
        assertFalse(originalAra.isEmpty());
        assertFalse(copyAra.isEmpty());
        assertEquals(1, copyAra.getAppliedNetworkActions(crac.getState("Contingency FR1 FR3", curativeInstant)).size());
        assertEquals(1, copyAra.getAppliedRangeActions(crac.getState("Contingency FR1 FR2", curativeInstant)).size());

        // reset the original one
        originalAra = new AppliedRemedialActions();
        assertTrue(originalAra.isEmpty());
        assertFalse(copyAra.isEmpty());
    }

    @Test
    void testCopyNetworkActionsAndAutomaticRangeActions() {
        // Add cnecs to create auto states
        crac.newFlowCnec()
            .withId("autoCnec")
            .withNetworkElement("BBE2AA1  FFR3AA1  1")
            .withInstant(AUTO_INSTANT_ID)
            .withContingency("Contingency FR1 FR3")
            .withOptimized(true)
            .withOperator("operator1")
            .withNominalVoltage(380.)
            .withIMax(5000.)
            .newThreshold()
            .withUnit(Unit.MEGAWATT)
            .withSide(TwoSides.ONE)
            .withMin(-1500.)
            .withMax(1500.)
            .add()
            .add();
        crac.newFlowCnec()
            .withId("autoCnec2")
            .withNetworkElement("BBE2AA1  FFR3AA1  1")
            .withInstant(AUTO_INSTANT_ID)
            .withContingency("Contingency FR1 FR2")
            .withOptimized(true)
            .withOperator("operator1")
            .withNominalVoltage(380.)
            .withIMax(5000.)
            .newThreshold()
            .withUnit(Unit.MEGAWATT)
            .withSide(TwoSides.ONE)
            .withMin(-1500.)
            .withMax(1500.)
            .add()
            .add();

        AppliedRemedialActions originalAra = new AppliedRemedialActions();
        originalAra.addAppliedNetworkAction(crac.getState("Contingency FR1 FR3", curativeInstant), networkAction);
        originalAra.addAppliedRangeAction(crac.getState("Contingency FR1 FR2", curativeInstant), pstRangeAction, 3.2);
        originalAra.addAppliedNetworkAction(crac.getState("Contingency FR1 FR3", autoInstant), autoNetworkAction);
        originalAra.addAppliedRangeAction(crac.getState("Contingency FR1 FR2", autoInstant), pstRangeAction, 2.3);

        // make a copy
        AppliedRemedialActions copyAra = originalAra.copyNetworkActionsAndAutomaticRangeActions();
        assertFalse(originalAra.isEmpty());
        assertFalse(copyAra.isEmpty());
        assertEquals(1, copyAra.getAppliedNetworkActions(crac.getState("Contingency FR1 FR3", curativeInstant)).size());
        assertEquals(0, copyAra.getAppliedRangeActions(crac.getState("Contingency FR1 FR2", curativeInstant)).size());
        assertEquals(1, copyAra.getAppliedNetworkActions(crac.getState("Contingency FR1 FR3", autoInstant)).size());
        assertEquals(1, copyAra.getAppliedRangeActions(crac.getState("Contingency FR1 FR2", autoInstant)).size());

        // reset the original one
        originalAra = new AppliedRemedialActions();
        assertTrue(originalAra.isEmpty());
        assertFalse(copyAra.isEmpty());
    }

    @Test
    void testApplyOn() {
        State state = crac.getState("Contingency FR1 FR3", curativeInstant);
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();
        appliedRemedialActions.addAppliedNetworkAction(state, networkAction);
        appliedRemedialActions.addAppliedRangeAction(state, pstRangeAction, pstRangeAction.convertTapToAngle(3));

        // the remedial actions are applied on a virtual network: what differs from the network is what a sensitivity
        // provider has to simulate
        VirtualNetwork baseCase = VirtualNetwork.of(network);
        List<Action> actions = appliedRemedialActions.applyOn(baseCase, state).toActions();
        assertEquals(2, actions.size());
        assertEquals(1, actions.stream().filter(TerminalsConnectionAction.class::isInstance).count());
        assertEquals(3, actions.stream().filter(PhaseTapChangerTapPositionAction.class::isInstance).map(PhaseTapChangerTapPositionAction.class::cast)
            .findFirst().orElseThrow().getTapPosition());
        assertTrue(baseCase.toActions().isEmpty());
        assertEquals(0, network.getTwoWindingsTransformer("BBE2AA1  BBE3AA1  1").getPhaseTapChanger().getTapPosition());

        // nothing is applied on the other states
        assertSame(baseCase, appliedRemedialActions.applyOn(baseCase, crac.getState("Contingency FR1 FR2", curativeInstant)));
    }
}
