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
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;

import java.util.Collection;
import java.util.Map;

/**
 * Whether a computation provider can simulate actions on a network, instead of having them applied on it: the kind
 * of action is the matter of its {@link SensitivityProviderSupport}, the rest does not depend on the provider.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class OperatorStrategySupport {

    private OperatorStrategySupport() {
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
        return AppliedRemedialActions.toPowsyblActions(networkActions, network).stream()
            .allMatch(action -> canSimulate(action, network, sensitivityProvider, parameters.getLoadFlowParameters()));
    }

    /**
     * Whether the sensitivity provider can simulate these set-points of range actions, instead of having them applied
     * on the network. The range actions are tested with the given set-points: the type of their actions does not
     * depend on it.
     */
    public static boolean canSimulate(Map<RangeAction<?>, Double> setpoints, Network network, String sensitivityProvider, SensitivityAnalysisParameters parameters) {
        try {
            return setpoints.entrySet().stream()
                .flatMap(e -> e.getKey().toActions(e.getValue(), network).stream())
                .allMatch(action -> canSimulate(action, network, sensitivityProvider, parameters.getLoadFlowParameters()));
        } catch (OpenRaoException | UnsupportedOperationException e) {
            // the range action cannot be converted to actions
            return false;
        }
    }

    /**
     * Whether the provider can simulate this action on this network
     */
    public static boolean canSimulate(Action action, Network network, String provider, LoadFlowParameters parameters) {
        return SensitivityProviderSupport.find(provider).canSimulate(action, parameters) && existsInNetwork(action, network);
    }
}
