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
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * State of the network elements targeted by the remedial actions of a CRAC: positions of the switches, taps of the
 * PSTs, active power of the injections, section counts of the shunt compensators. The connection of the terminals
 * is not tracked here: it results from the topology, see {@link TopologyState}.
 * <p>
 * It is made of the network itself, which the RAO never modifies and which therefore stays in its initial state, on
 * top of which the values modified by the remedial actions applied since then are tracked. The network must not be
 * modified as long as this object, or a state deduced from it, is used.
 * <p>
 * This object is immutable: applying remedial actions returns a new state.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class NetworkElementsState {

    // same tolerance as the one of the network modifications of powsybl-core
    private static final double EPSILON = 1e-10;

    // the network, in its initial state: it gives the values which have not been modified
    private final Network network;
    // values modified since the initial network
    private final Map<String, Boolean> switchOpen;
    private final Map<String, Integer> pstTap;
    private final Map<String, Double> generatorTargetP;
    private final Map<String, Double> loadP0;
    private final Map<String, Double> boundaryLineP0;
    private final Map<String, Integer> shuntSectionCount;

    private NetworkElementsState(Network network, Map<String, Boolean> switchOpen, Map<String, Integer> pstTap, Map<String, Double> generatorTargetP,
                                 Map<String, Double> loadP0, Map<String, Double> boundaryLineP0, Map<String, Integer> shuntSectionCount) {
        this.network = network;
        this.switchOpen = switchOpen;
        this.pstTap = pstTap;
        this.generatorTargetP = generatorTargetP;
        this.loadP0 = loadP0;
        this.boundaryLineP0 = boundaryLineP0;
        this.shuntSectionCount = shuntSectionCount;
    }

    /**
     * Takes the network as the initial state: the RAO never modifies it, so it stays in the state it has when this
     * method is called. No copy is made.
     */
    static NetworkElementsState fromNetwork(Network network) {
        return new NetworkElementsState(Objects.requireNonNull(network), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    // ----- current values

    private PhaseTapChanger getPhaseTapChanger(String transformerId) {
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer(transformerId);
        return transformer != null ? transformer.getPhaseTapChanger() : null;
    }

    /**
     * @return whether the switch is open, null if it does not exist
     */
    Boolean isSwitchOpen(String switchId) {
        Boolean open = switchOpen.get(switchId);
        if (open != null) {
            return open;
        }
        Switch aSwitch = network.getSwitch(switchId);
        return aSwitch != null ? aSwitch.isOpen() : null;
    }

    /**
     * @return the tap of the PST, null if it does not exist
     */
    Integer getPstTap(String transformerId) {
        Integer tap = pstTap.get(transformerId);
        if (tap != null) {
            return tap;
        }
        PhaseTapChanger phaseTapChanger = getPhaseTapChanger(transformerId);
        return phaseTapChanger != null ? phaseTapChanger.getTapPosition() : null;
    }

    /**
     * @return the target P of the generator, null if it does not exist
     */
    Double getGeneratorTargetP(String generatorId) {
        Double targetP = generatorTargetP.get(generatorId);
        if (targetP != null) {
            return targetP;
        }
        Generator generator = network.getGenerator(generatorId);
        return generator != null ? generator.getTargetP() : null;
    }

    /**
     * @return the P0 of the load, null if it does not exist
     */
    Double getLoadP0(String loadId) {
        Double p0 = loadP0.get(loadId);
        if (p0 != null) {
            return p0;
        }
        Load load = network.getLoad(loadId);
        return load != null ? load.getP0() : null;
    }

    /**
     * @return the P0 of the boundary line, null if it does not exist
     */
    private Double getBoundaryLineP0(String boundaryLineId) {
        Double p0 = boundaryLineP0.get(boundaryLineId);
        if (p0 != null) {
            return p0;
        }
        BoundaryLine boundaryLine = network.getBoundaryLine(boundaryLineId);
        return boundaryLine != null ? boundaryLine.getP0() : null;
    }

    // ----- impact of the network actions

    /**
     * Same as {@code NetworkAction::hasImpactOnNetwork}, without reading the network
     */
    boolean hasImpact(NetworkAction networkAction, Set<String> hvdcLinesInAcEmulation, TopologyState topologyState) {
        return networkAction.getElementaryActions().stream().anyMatch(action -> hasImpact(action, hvdcLinesInAcEmulation, topologyState));
    }

    /**
     * Whether an elementary action would modify the network
     */
    boolean hasImpact(Action action, Set<String> hvdcLinesInAcEmulation, TopologyState topologyState) {
        if (action instanceof SwitchPair switchPair) {
            Boolean toOpenIsOpen = isSwitchOpen(switchPair.getSwitchToOpenId());
            Boolean toCloseIsOpen = isSwitchOpen(switchPair.getSwitchToCloseId());
            // a switch pair on a missing switch cannot be applied: it has no impact
            return toOpenIsOpen != null && toCloseIsOpen != null && (!toOpenIsOpen || toCloseIsOpen);
        }
        return getImpact(action, hvdcLinesInAcEmulation, topologyState) == NetworkModificationImpact.HAS_IMPACT_ON_NETWORK;
    }

    /**
     * Same as {@code NetworkAction::canBeApplied}, without reading the network
     */
    boolean canBeApplied(NetworkAction networkAction, Set<String> hvdcLinesInAcEmulation, TopologyState topologyState) {
        return networkAction.getElementaryActions().stream().allMatch(action -> {
            if (action instanceof SwitchPair switchPair) {
                Boolean toOpenIsOpen = isSwitchOpen(switchPair.getSwitchToOpenId());
                Boolean toCloseIsOpen = isSwitchOpen(switchPair.getSwitchToCloseId());
                checkSwitchPair(switchPair, toOpenIsOpen, toCloseIsOpen);
                // It is only applicable if, initially, one switch was closed and the other was open.
                return !toOpenIsOpen.equals(toCloseIsOpen);
            }
            return getImpact(action, hvdcLinesInAcEmulation, topologyState) != NetworkModificationImpact.CANNOT_BE_APPLIED;
        });
    }

    private static void checkSwitchPair(SwitchPair switchPair, Boolean toOpenIsOpen, Boolean toCloseIsOpen) {
        if (toOpenIsOpen == null || toCloseIsOpen == null) {
            throw new OpenRaoException(String.format("Switch %s or %s does not exist in the network", switchPair.getSwitchToOpenId(), switchPair.getSwitchToCloseId()));
        }
    }

    /**
     * Mirrors {@code NetworkModification::hasImpactOnNetwork} of the modification of the action, for the kinds of
     * actions which can be defined in a CRAC.
     */
    private NetworkModificationImpact getImpact(Action action, Set<String> hvdcLinesInAcEmulation, TopologyState topologyState) {
        return switch (action) {
            case SwitchAction switchAction -> {
                Boolean open = isSwitchOpen(switchAction.getSwitchId());
                yield impact(open == null, open != null && open == switchAction.isOpen());
            }
            // the connection of the terminals results from the topology
            case TerminalsConnectionAction terminalsAction -> topologyState.getImpact(terminalsAction);
            case PhaseTapChangerTapPositionAction tapAction -> getImpact(tapAction);
            case GeneratorAction generatorAction -> getImpact(generatorAction);
            case LoadAction loadAction -> {
                checkSupported(action, loadAction.getReactivePowerValue().isEmpty());
                yield getActivePowerImpact(getLoadP0(loadAction.getLoadId()), loadAction.getActivePowerValue().orElse(Double.NaN), loadAction.isRelativeValue());
            }
            case BoundaryLineAction boundaryLineAction -> {
                checkSupported(action, boundaryLineAction.getReactivePowerValue().isEmpty());
                yield getActivePowerImpact(getBoundaryLineP0(boundaryLineAction.getBoundaryLineId()),
                    boundaryLineAction.getActivePowerValue().orElse(Double.NaN), boundaryLineAction.isRelativeValue());
            }
            case ShuntCompensatorPositionAction shuntAction -> {
                ShuntCompensator shunt = network.getShuntCompensator(shuntAction.getShuntCompensatorId());
                if (shunt == null) {
                    yield NetworkModificationImpact.CANNOT_BE_APPLIED;
                }
                int sectionCount = shuntSectionCount.getOrDefault(shunt.getId(), shunt.getSectionCount());
                yield impact(shuntAction.getSectionCount() > shunt.getMaximumSectionCount() || shuntAction.getSectionCount() < 0,
                    sectionCount == shuntAction.getSectionCount());
            }
            case HvdcAction hvdcAction -> getImpact(hvdcAction, hvdcLinesInAcEmulation);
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

    private NetworkModificationImpact getImpact(PhaseTapChangerTapPositionAction tapAction) {
        checkSupported(tapAction, tapAction.getSide().isEmpty());
        Integer tap = getPstTap(tapAction.getTransformerId());
        if (tap == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        PhaseTapChanger phaseTapChanger = getPhaseTapChanger(tapAction.getTransformerId());
        int newTap = tapAction.getTapPosition() + (tapAction.isRelativeValue() ? tap : 0);
        return impact(newTap < phaseTapChanger.getLowTapPosition() || newTap > phaseTapChanger.getHighTapPosition(), newTap == tap);
    }

    private NetworkModificationImpact getImpact(GeneratorAction generatorAction) {
        checkSupported(generatorAction, generatorAction.isVoltageRegulatorOn().isEmpty() && generatorAction.getTargetV().isEmpty() && generatorAction.getTargetQ().isEmpty());
        return getActivePowerImpact(getGeneratorTargetP(generatorAction.getGeneratorId()),
            generatorAction.getActivePowerValue().orElse(Double.NaN), generatorAction.isActivePowerRelativeValue().orElse(false));
    }

    private static NetworkModificationImpact getActivePowerImpact(Double currentValue, double newValue, boolean relative) {
        if (currentValue == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        // no new value: nothing is modified
        return impact(false, Double.isNaN(newValue) || Math.abs(newValue - (relative ? 0 : currentValue)) < EPSILON);
    }

    private NetworkModificationImpact getImpact(HvdcAction hvdcAction, Set<String> hvdcLinesInAcEmulation) {
        checkSupported(hvdcAction, hvdcAction.getActivePowerSetpoint().isEmpty() && hvdcAction.getConverterMode().isEmpty()
            && hvdcAction.getDroop().isEmpty() && hvdcAction.getP0().isEmpty());
        HvdcLine hvdcLine = network.getHvdcLine(hvdcAction.getHvdcId());
        if (hvdcLine == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        boolean withAcEmulationControl = hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class) != null;
        return impact(false, !withAcEmulationControl || hvdcAction.isAcEmulationEnabled().isEmpty()
            || hvdcAction.isAcEmulationEnabled().get() == hvdcLinesInAcEmulation.contains(hvdcAction.getHvdcId()));
    }

    // ----- application of the remedial actions

    private final class Builder {
        private final Map<String, Boolean> newSwitchOpen = new HashMap<>(switchOpen);
        private final Map<String, Integer> newPstTap = new HashMap<>(pstTap);
        private final Map<String, Double> newGeneratorTargetP = new HashMap<>(generatorTargetP);
        private final Map<String, Double> newLoadP0 = new HashMap<>(loadP0);
        private final Map<String, Double> newBoundaryLineP0 = new HashMap<>(boundaryLineP0);
        private final Map<String, Integer> newShuntSectionCount = new HashMap<>(shuntSectionCount);

        private NetworkElementsState build() {
            return new NetworkElementsState(network, newSwitchOpen, newPstTap, newGeneratorTargetP, newLoadP0, newBoundaryLineP0, newShuntSectionCount);
        }
    }

    /**
     * State once the network action is applied. As {@code NetworkAction::apply}, nothing is applied if the network
     * action cannot be applied. The AC emulation of the HVDC lines is not tracked here.
     *
     * @return the new state, and the ids of the PSTs and injections whose value has been modified
     */
    NetworkElementsState withNetworkAction(NetworkAction networkAction, Set<String> hvdcLinesInAcEmulation, TopologyState topologyState, Set<String> modifiedElements) {
        if (networkAction.getElementaryActions().stream().noneMatch(NetworkElementsState::isTracked)
            || !canBeApplied(networkAction, hvdcLinesInAcEmulation, topologyState)) {
            return this;
        }
        Builder builder = new Builder();
        for (Action action : networkAction.getElementaryActions()) {
            switch (action) {
                case SwitchAction switchAction -> builder.newSwitchOpen.put(switchAction.getSwitchId(), switchAction.isOpen());
                case SwitchPair switchPair -> {
                    builder.newSwitchOpen.put(switchPair.getSwitchToOpenId(), true);
                    builder.newSwitchOpen.put(switchPair.getSwitchToCloseId(), false);
                }
                case PhaseTapChangerTapPositionAction tapAction -> {
                    int currentTap = builder.newPstTap.getOrDefault(tapAction.getTransformerId(), getPstTap(tapAction.getTransformerId()));
                    builder.newPstTap.put(tapAction.getTransformerId(), tapAction.getTapPosition() + (tapAction.isRelativeValue() ? currentTap : 0));
                    modifiedElements.add(tapAction.getTransformerId());
                }
                case GeneratorAction generatorAction -> generatorAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = builder.newGeneratorTargetP.getOrDefault(generatorAction.getGeneratorId(), getGeneratorTargetP(generatorAction.getGeneratorId()));
                    builder.newGeneratorTargetP.put(generatorAction.getGeneratorId(), value + (generatorAction.isActivePowerRelativeValue().orElse(false) ? currentValue : 0));
                    modifiedElements.add(generatorAction.getGeneratorId());
                });
                case LoadAction loadAction -> loadAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = builder.newLoadP0.getOrDefault(loadAction.getLoadId(), getLoadP0(loadAction.getLoadId()));
                    builder.newLoadP0.put(loadAction.getLoadId(), value + (loadAction.isRelativeValue() ? currentValue : 0));
                    modifiedElements.add(loadAction.getLoadId());
                });
                case BoundaryLineAction boundaryLineAction -> boundaryLineAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = builder.newBoundaryLineP0.getOrDefault(boundaryLineAction.getBoundaryLineId(), getBoundaryLineP0(boundaryLineAction.getBoundaryLineId()));
                    builder.newBoundaryLineP0.put(boundaryLineAction.getBoundaryLineId(), value + (boundaryLineAction.isRelativeValue() ? currentValue : 0));
                });
                case ShuntCompensatorPositionAction shuntAction -> builder.newShuntSectionCount.put(shuntAction.getShuntCompensatorId(), shuntAction.getSectionCount());
                default -> {
                    // HVDC actions and connection of terminals: nothing is tracked here
                }
            }
        }
        return builder.build();
    }

    private static boolean isTracked(Action action) {
        return !(action instanceof HvdcAction) && !(action instanceof TerminalsConnectionAction);
    }

    /**
     * State once the set-points of the range actions are applied
     */
    NetworkElementsState withSetpoints(Map<RangeAction<?>, Double> setpoints) {
        Builder builder = new Builder();
        setpoints.forEach((rangeAction, setpoint) -> {
            if (rangeAction instanceof PstRangeAction pstRangeAction && getPhaseTapChanger(pstRangeAction.getNetworkElementId()) != null) {
                builder.newPstTap.put(pstRangeAction.getNetworkElementId(), pstRangeAction.convertAngleToTap(setpoint));
            } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
                injectionRangeAction.getInjectionDistributionKeysIds().forEach((injectionId, key) -> {
                    // same convention as InjectionRangeAction::apply
                    if (network.getGenerator(injectionId) != null) {
                        builder.newGeneratorTargetP.put(injectionId, setpoint * key);
                    } else if (network.getLoad(injectionId) != null) {
                        builder.newLoadP0.put(injectionId, -setpoint * key);
                    }
                });
            }
        });
        return builder.build();
    }

    /**
     * Set-point of a range action deduced from the state of its network elements, as {@code RangeAction::getCurrentSetpoint}
     * would read it in the network. Only for PST and injection range actions.
     */
    double getSetpoint(RangeAction<?> rangeAction) {
        if (rangeAction instanceof PstRangeAction pstRangeAction) {
            return pstRangeAction.convertTapToAngle(getPstTap(pstRangeAction.getNetworkElementId()));
        } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
            // same computation as IidmInjectionHelper::getCurrentSetpoint
            double[] setpoints = injectionRangeAction.getInjectionDistributionKeysIds().entrySet().stream()
                .mapToDouble(entry -> {
                    Double targetP = getGeneratorTargetP(entry.getKey());
                    return targetP != null ? targetP / entry.getValue() : -getLoadP0(entry.getKey()) / entry.getValue();
                })
                .sorted()
                .toArray();
            if (setpoints.length > 1 && Math.abs(setpoints[0] - setpoints[setpoints.length - 1]) >= 1) {
                throw new OpenRaoException("Cannot evaluate reference setpoint of InjectionRangeAction, as the injections are not distributed according to their key");
            }
            return setpoints[0];
        }
        throw new OpenRaoException(String.format("The set-point of range action %s cannot be deduced from the state of its network elements", rangeAction.getId()));
    }

    boolean isTargetedBy(RangeAction<?> rangeAction, Set<String> elements) {
        if (rangeAction instanceof PstRangeAction pstRangeAction) {
            return elements.contains(pstRangeAction.getNetworkElementId());
        } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
            return injectionRangeAction.getInjectionDistributionKeysIds().keySet().stream().anyMatch(elements::contains);
        }
        return false;
    }
}
