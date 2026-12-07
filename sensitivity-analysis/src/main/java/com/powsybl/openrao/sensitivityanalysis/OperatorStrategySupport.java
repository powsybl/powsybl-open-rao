/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.AreaInterchangeTargetAction;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.HvdcAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.RatioTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ThreeWindingsTransformer;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;

import java.util.Collection;
import java.util.Map;

/**
 * Actions OpenLoadFlow can simulate in the operator strategies of a sensitivity analysis.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class OperatorStrategySupport {

    private static final String PROVIDER_WITH_OPERATOR_STRATEGIES = "OpenLoadFlow";

    private OperatorStrategySupport() {
    }

    /**
     * @param hvdcAcEmulation whether the load flow models the AC emulation of the HVDC lines
     */
    public record Mode(boolean dc, boolean distributedSlack, boolean hvdcAcEmulation) {

        public Mode(boolean dc, boolean distributedSlack) {
            this(dc, distributedSlack, true);
        }

        public static Mode of(SensitivityAnalysisParameters parameters) {
            return new Mode(parameters.getLoadFlowParameters().isDc(), parameters.getLoadFlowParameters().isDistributedSlack(),
                parameters.getLoadFlowParameters().isHvdcAcEmulation());
        }

        @Override
        public String toString() {
            return (dc ? "DC" : "AC") + (distributedSlack ? " with distributed slack" : "");
        }
    }

    /**
     * In AC, OpenLoadFlow applies the actions before running a load flow: the actions of the load flow are supported.
     * In DC, it only accepts the Woodbury (fast DC) actions and the ones which change injections.
     */
    public static boolean isSupported(Action action, Mode mode) {
        if (action instanceof PhaseTapChangerTapPositionAction || action instanceof TerminalsConnectionAction || action instanceof SwitchAction
            || action instanceof GeneratorAction || action instanceof LoadAction) {
            return true;
        }
        if (action instanceof HvdcAction hvdcAction) {
            if (hvdcAction.isAcEmulationEnabled().orElse(false) || hvdcAction.getDroop().isPresent() || hvdcAction.getP0().isPresent()) {
                // activating or tuning the AC emulation is not supported
                return false;
            }
            boolean deactivatesAcEmulation = hvdcAction.isAcEmulationEnabled().isPresent();
            if (!deactivatesAcEmulation && hvdcAction.getActivePowerSetpoint().isEmpty()) {
                return false;
            }
            // in DC, the AC emulation cannot be deactivated by an action if the load flow models it
            return !(deactivatesAcEmulation && mode.dc() && mode.hvdcAcEmulation());
        }
        if (action instanceof ShuntCompensatorPositionAction) {
            return !mode.dc();
        }
        return false;
    }

    /**
     * False e.g. for a connection action on a boundary line which is not a half of a tie line: it is not a branch.
     */
    public static boolean existsInNetwork(Action action, Network network) {
        if (action instanceof TerminalsConnectionAction terminalsConnectionAction) {
            // a paired boundary line is a half of a tie line: the sensitivity provider operates the tie line
            BoundaryLine boundaryLine = network.getBoundaryLine(terminalsConnectionAction.getElementId());
            return network.getBranch(terminalsConnectionAction.getElementId()) != null || network.getThreeWindingsTransformer(terminalsConnectionAction.getElementId()) != null
                || boundaryLine != null && boundaryLine.isPaired();
        }
        if (action instanceof SwitchAction switchAction) {
            return network.getSwitch(switchAction.getSwitchId()) != null;
        }
        if (action instanceof PhaseTapChangerTapPositionAction pstAction) {
            return hasPhaseTapChanger(pstAction, network);
        }
        if (action instanceof RatioTapChangerTapPositionAction rtcAction) {
            return hasRatioTapChanger(rtcAction, network);
        }
        if (action instanceof GeneratorAction generatorAction) {
            return network.getGenerator(generatorAction.getGeneratorId()) != null;
        }
        if (action instanceof LoadAction loadAction) {
            return network.getLoad(loadAction.getLoadId()) != null;
        }
        if (action instanceof HvdcAction hvdcAction) {
            return network.getHvdcLine(hvdcAction.getHvdcId()) != null;
        }
        if (action instanceof ShuntCompensatorPositionAction shuntAction) {
            return network.getShuntCompensator(shuntAction.getShuntCompensatorId()) != null;
        }
        if (action instanceof AreaInterchangeTargetAction areaAction) {
            return network.getArea(areaAction.getAreaId()) != null;
        }
        return false;
    }

    private static boolean hasPhaseTapChanger(PhaseTapChangerTapPositionAction pstAction, Network network) {
        TwoWindingsTransformer twoWindingsTransformer = network.getTwoWindingsTransformer(pstAction.getTransformerId());
        if (twoWindingsTransformer != null) {
            return twoWindingsTransformer.hasPhaseTapChanger();
        }
        ThreeWindingsTransformer threeWindingsTransformer = network.getThreeWindingsTransformer(pstAction.getTransformerId());
        if (threeWindingsTransformer == null) {
            return false;
        }
        return pstAction.getSide()
            .map(side -> threeWindingsTransformer.getLeg(side).hasPhaseTapChanger())
            .orElseGet(() -> threeWindingsTransformer.getLegStream().anyMatch(ThreeWindingsTransformer.Leg::hasPhaseTapChanger));
    }

    private static boolean hasRatioTapChanger(RatioTapChangerTapPositionAction rtcAction, Network network) {
        TwoWindingsTransformer twoWindingsTransformer = network.getTwoWindingsTransformer(rtcAction.getTransformerId());
        if (twoWindingsTransformer != null) {
            return twoWindingsTransformer.hasRatioTapChanger();
        }
        ThreeWindingsTransformer threeWindingsTransformer = network.getThreeWindingsTransformer(rtcAction.getTransformerId());
        if (threeWindingsTransformer == null) {
            return false;
        }
        return rtcAction.getSide()
            .map(side -> threeWindingsTransformer.getLeg(side).hasRatioTapChanger())
            .orElseGet(() -> threeWindingsTransformer.getLegStream().anyMatch(ThreeWindingsTransformer.Leg::hasRatioTapChanger));
    }

    /**
     * Whether the sensitivity provider can simulate all these network actions, instead of having them applied on the
     * network. Only the structure of the network is read.
     */
    public static boolean canSimulate(Collection<NetworkAction> networkActions, Network network, String sensitivityProvider, SensitivityAnalysisParameters parameters) {
        if (!PROVIDER_WITH_OPERATOR_STRATEGIES.equals(sensitivityProvider)) {
            return false;
        }
        Mode mode = Mode.of(parameters);
        return AppliedRemedialActions.toPowsyblActions(networkActions, network).stream().allMatch(action -> isSupported(action, network, mode));
    }

    /**
     * Whether the sensitivity provider can simulate these set-points of range actions, instead of having them applied
     * on the network. The range actions are tested with the given set-points: the type of their actions does not
     * depend on it.
     */
    public static boolean canSimulate(Map<RangeAction<?>, Double> setpoints, Network network, String sensitivityProvider, SensitivityAnalysisParameters parameters) {
        if (!PROVIDER_WITH_OPERATOR_STRATEGIES.equals(sensitivityProvider)) {
            return false;
        }
        Mode mode = Mode.of(parameters);
        try {
            return setpoints.entrySet().stream()
                .flatMap(e -> e.getKey().toActions(e.getValue(), network).stream())
                .allMatch(action -> isSupported(action, network, mode));
        } catch (OpenRaoException | UnsupportedOperationException e) {
            // the range action cannot be converted to actions
            return false;
        }
    }

    public static boolean isSupported(Action action, Network network, Mode mode) {
        return isSupported(action, mode) && existsInNetwork(action, network);
    }
}
