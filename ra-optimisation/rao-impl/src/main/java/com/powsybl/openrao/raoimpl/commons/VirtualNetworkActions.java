/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.action.BoundaryLineAction;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.HvdcAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.modification.NetworkModificationImpact;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
import com.powsybl.iidm.network.util.HypotheticalTopology;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;

import java.util.List;
import java.util.Set;

/**
 * What the elementary actions of the network actions do on a {@link VirtualNetwork}: whether they can be applied and
 * have an impact, and what they change. It mirrors what their network modifications do on a network, for the kinds
 * of actions which can be defined in a CRAC.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class VirtualNetworkActions {

    // same tolerance as the one of the network modifications of powsybl-core
    private static final double EPSILON = 1e-10;

    private VirtualNetworkActions() {
        // utility class
    }

    /**
     * Same as {@code NetworkAction::hasImpactOnNetwork}
     */
    static boolean hasImpact(NetworkAction networkAction, VirtualNetwork network) {
        return networkAction.getElementaryActions().stream().anyMatch(action -> hasImpact(action, network));
    }

    /**
     * Whether an elementary action would modify the network
     */
    static boolean hasImpact(Action action, VirtualNetwork network) {
        if (action instanceof SwitchPair switchPair) {
            Boolean toOpenIsOpen = network.isSwitchOpen(switchPair.getSwitchToOpenId());
            Boolean toCloseIsOpen = network.isSwitchOpen(switchPair.getSwitchToCloseId());
            // a switch pair on a missing switch cannot be applied: it has no impact
            return toOpenIsOpen != null && toCloseIsOpen != null && (!toOpenIsOpen || toCloseIsOpen);
        }
        return getImpact(action, network) == NetworkModificationImpact.HAS_IMPACT_ON_NETWORK;
    }

    /**
     * Same as {@code NetworkAction::canBeApplied}
     */
    static boolean canBeApplied(NetworkAction networkAction, VirtualNetwork network) {
        return networkAction.getElementaryActions().stream().allMatch(action -> {
            if (action instanceof SwitchPair switchPair) {
                Boolean toOpenIsOpen = network.isSwitchOpen(switchPair.getSwitchToOpenId());
                Boolean toCloseIsOpen = network.isSwitchOpen(switchPair.getSwitchToCloseId());
                if (toOpenIsOpen == null || toCloseIsOpen == null) {
                    throw new OpenRaoException(String.format("Switch %s or %s does not exist in the network", switchPair.getSwitchToOpenId(), switchPair.getSwitchToCloseId()));
                }
                // It is only applicable if, initially, one switch was closed and the other was open.
                return !toOpenIsOpen.equals(toCloseIsOpen);
            }
            return getImpact(action, network) != NetworkModificationImpact.CANNOT_BE_APPLIED;
        });
    }

    /**
     * Mirrors {@code NetworkModification::hasImpactOnNetwork} of the modification of the action
     */
    private static NetworkModificationImpact getImpact(Action action, VirtualNetwork network) {
        return switch (action) {
            case SwitchAction switchAction -> {
                Boolean open = network.isSwitchOpen(switchAction.getSwitchId());
                yield impact(open == null, open != null && open == switchAction.isOpen());
            }
            case TerminalsConnectionAction terminalsAction -> getImpact(terminalsAction, network);
            case PhaseTapChangerTapPositionAction tapAction -> getImpact(tapAction, network);
            case GeneratorAction generatorAction -> {
                checkSupported(generatorAction, generatorAction.isVoltageRegulatorOn().isEmpty() && generatorAction.getTargetV().isEmpty() && generatorAction.getTargetQ().isEmpty());
                yield getActivePowerImpact(network.getGeneratorTargetP(generatorAction.getGeneratorId()),
                    generatorAction.getActivePowerValue().orElse(Double.NaN), generatorAction.isActivePowerRelativeValue().orElse(false));
            }
            case LoadAction loadAction -> {
                checkSupported(action, loadAction.getReactivePowerValue().isEmpty());
                yield getActivePowerImpact(network.getLoadP0(loadAction.getLoadId()), loadAction.getActivePowerValue().orElse(Double.NaN), loadAction.isRelativeValue());
            }
            case BoundaryLineAction boundaryLineAction -> {
                checkSupported(action, boundaryLineAction.getReactivePowerValue().isEmpty());
                yield getActivePowerImpact(network.getBoundaryLineP0(boundaryLineAction.getBoundaryLineId()),
                    boundaryLineAction.getActivePowerValue().orElse(Double.NaN), boundaryLineAction.isRelativeValue());
            }
            case ShuntCompensatorPositionAction shuntAction -> {
                ShuntCompensator shunt = network.getBaseNetwork().getShuntCompensator(shuntAction.getShuntCompensatorId());
                if (shunt == null) {
                    yield NetworkModificationImpact.CANNOT_BE_APPLIED;
                }
                yield impact(shuntAction.getSectionCount() > shunt.getMaximumSectionCount() || shuntAction.getSectionCount() < 0,
                    network.getShuntSectionCount(shunt.getId()) == shuntAction.getSectionCount());
            }
            case HvdcAction hvdcAction -> getImpact(hvdcAction, network);
            default -> throw new OpenRaoException(String.format("Unable to evaluate the impact of action %s of type %s without reading the network", action.getId(), action.getType()));
        };
    }

    private static NetworkModificationImpact impact(boolean cannotBeApplied, boolean noImpact) {
        if (cannotBeApplied) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        return noImpact ? NetworkModificationImpact.NO_IMPACT_ON_NETWORK : NetworkModificationImpact.HAS_IMPACT_ON_NETWORK;
    }

    private static void checkSupported(Action action, boolean supported) {
        if (!supported) {
            throw new OpenRaoException(String.format("Unable to evaluate the impact of action %s without reading the network: it modifies an attribute which is not tracked", action.getId()));
        }
    }

    /**
     * Mirrors {@code AbstractConnectDisconnectModification::hasImpactOnNetwork} of powsybl-core: the action cannot be
     * applied on an element which cannot be connected or which does not have the requested side, and it has no
     * impact if the terminals are already in the requested state. The connection of the terminals results from the
     * topology.
     */
    private static NetworkModificationImpact getImpact(TerminalsConnectionAction terminalsAction, VirtualNetwork network) {
        ThreeSides side = terminalsAction.getSide().orElse(null);
        List<Terminal> terminals = TopologyHypotheses.getTerminals(network.getBaseNetwork(), terminalsAction.getElementId(), side);
        if (terminals.isEmpty()) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        HypotheticalTopology topology = network.getTopology();
        boolean connecting = !terminalsAction.isOpen();
        return impact(false, terminals.stream().allMatch(terminal -> topology.isConnected(terminal) == connecting));
    }

    private static NetworkModificationImpact getImpact(PhaseTapChangerTapPositionAction tapAction, VirtualNetwork network) {
        checkSupported(tapAction, tapAction.getSide().isEmpty());
        Integer tap = network.getPstTap(tapAction.getTransformerId());
        if (tap == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        PhaseTapChanger phaseTapChanger = network.getBaseNetwork().getTwoWindingsTransformer(tapAction.getTransformerId()).getPhaseTapChanger();
        int newTap = tapAction.getTapPosition() + (tapAction.isRelativeValue() ? tap : 0);
        return impact(newTap < phaseTapChanger.getLowTapPosition() || newTap > phaseTapChanger.getHighTapPosition(), newTap == tap);
    }

    private static NetworkModificationImpact getActivePowerImpact(Double currentValue, double newValue, boolean relative) {
        if (currentValue == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        // no new value: nothing is modified
        return impact(false, Double.isNaN(newValue) || Math.abs(newValue - (relative ? 0 : currentValue)) < EPSILON);
    }

    private static NetworkModificationImpact getImpact(HvdcAction hvdcAction, VirtualNetwork network) {
        checkSupported(hvdcAction, hvdcAction.getActivePowerSetpoint().isEmpty() && hvdcAction.getConverterMode().isEmpty()
            && hvdcAction.getDroop().isEmpty() && hvdcAction.getP0().isEmpty());
        HvdcLine hvdcLine = network.getBaseNetwork().getHvdcLine(hvdcAction.getHvdcId());
        if (hvdcLine == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        boolean withAcEmulationControl = hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class) != null;
        return impact(false, !withAcEmulationControl || hvdcAction.isAcEmulationEnabled().isEmpty()
            || hvdcAction.isAcEmulationEnabled().get() == network.isInAcEmulation(hvdcAction.getHvdcId()));
    }

    /**
     * What the network action changes in the network, which must be the one it can be applied on.
     *
     * @param modifiedElements the ids of the PSTs and injections whose value is modified are added to it
     */
    static NetworkDelta apply(NetworkAction networkAction, VirtualNetwork network, Set<String> modifiedElements) {
        NetworkDelta.Builder builder = network.getDelta().toBuilder();
        for (Action action : networkAction.getElementaryActions()) {
            switch (action) {
                case SwitchAction switchAction -> builder.setSwitchOpen(switchAction.getSwitchId(), switchAction.isOpen());
                case SwitchPair switchPair -> {
                    builder.setSwitchOpen(switchPair.getSwitchToOpenId(), true);
                    builder.setSwitchOpen(switchPair.getSwitchToCloseId(), false);
                }
                case TerminalsConnectionAction terminalsAction ->
                    builder.setConnected(terminalsAction.getElementId(), terminalsAction.getSide().orElse(null), !terminalsAction.isOpen());
                case PhaseTapChangerTapPositionAction tapAction -> {
                    // a previous elementary action of the network action may have modified the value
                    int currentTap = orElse(builder.getPstTap(tapAction.getTransformerId()), network.getPstTap(tapAction.getTransformerId()));
                    builder.setPstTap(tapAction.getTransformerId(), tapAction.getTapPosition() + (tapAction.isRelativeValue() ? currentTap : 0));
                    modifiedElements.add(tapAction.getTransformerId());
                }
                case GeneratorAction generatorAction -> generatorAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = orElse(builder.getGeneratorTargetP(generatorAction.getGeneratorId()), network.getGeneratorTargetP(generatorAction.getGeneratorId()));
                    builder.setGeneratorTargetP(generatorAction.getGeneratorId(), value + (generatorAction.isActivePowerRelativeValue().orElse(false) ? currentValue : 0));
                    modifiedElements.add(generatorAction.getGeneratorId());
                });
                case LoadAction loadAction -> loadAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = orElse(builder.getLoadP0(loadAction.getLoadId()), network.getLoadP0(loadAction.getLoadId()));
                    builder.setLoadP0(loadAction.getLoadId(), value + (loadAction.isRelativeValue() ? currentValue : 0));
                    modifiedElements.add(loadAction.getLoadId());
                });
                case BoundaryLineAction boundaryLineAction -> boundaryLineAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = orElse(builder.getBoundaryLineP0(boundaryLineAction.getBoundaryLineId()), network.getBoundaryLineP0(boundaryLineAction.getBoundaryLineId()));
                    builder.setBoundaryLineP0(boundaryLineAction.getBoundaryLineId(), value + (boundaryLineAction.isRelativeValue() ? currentValue : 0));
                });
                case ShuntCompensatorPositionAction shuntAction -> builder.setShuntSectionCount(shuntAction.getShuntCompensatorId(), shuntAction.getSectionCount());
                case HvdcAction hvdcAction -> hvdcAction.isAcEmulationEnabled().ifPresent(enabled -> builder.setHvdcAcEmulation(hvdcAction.getHvdcId(), enabled));
                default -> {
                    // the other actions cannot be applied (see getImpact)
                }
            }
        }
        return builder.build();
    }

    private static <T> T orElse(T value, T defaultValue) {
        return value != null ? value : defaultValue;
    }
}
