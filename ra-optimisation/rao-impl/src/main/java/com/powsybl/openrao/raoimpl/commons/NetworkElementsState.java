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
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * State of the network elements targeted by the remedial actions of a CRAC: positions of the switches, taps of the
 * PSTs, active power of the injections, section counts of the shunt compensators.
 * <p>
 * It is made of a snapshot of the initial network, taken once, on top of which the values modified by the remedial
 * actions applied since then are tracked. It makes it possible to know whether a network action can be applied or
 * has an impact without reading the state of the network.
 * <p>
 * This object is immutable: applying remedial actions returns a new state.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class NetworkElementsState {

    // same tolerance as the one of the network modifications of powsybl-core
    private static final double EPSILON = 1e-10;

    /**
     * Values read in the initial network, for the elements targeted by the remedial actions of the CRAC. An element
     * of {@code knownElements} which has no value does not exist in the network (or does not have the expected type).
     */
    private record Snapshot(Set<String> knownElements,
                            Map<String, Boolean> switchOpen,
                            Map<String, Integer> pstTap,
                            Map<String, int[]> pstTapRange,
                            Map<String, Double> generatorTargetP,
                            Map<String, Double> loadP0,
                            Map<String, Double> boundaryLineP0,
                            Map<String, Integer> shuntSectionCount,
                            Map<String, Integer> shuntMaximumSectionCount,
                            Map<String, Boolean> hvdcLineWithAcEmulationControl,
                            Map<String, boolean[]> terminalsConnected,
                            Set<String> elementsWithNodeBreakerTerminals) {
    }

    private final Snapshot initial;
    // values modified since the initial network
    private final Map<String, Boolean> switchOpen;
    private final Map<String, Integer> pstTap;
    private final Map<String, Double> generatorTargetP;
    private final Map<String, Double> loadP0;
    private final Map<String, Double> boundaryLineP0;
    private final Map<String, Integer> shuntSectionCount;
    // connection of the terminals of the elements targeted by a terminals connection action (bus/breaker topology only)
    private final Map<String, boolean[]> terminalsConnected;

    private NetworkElementsState(Snapshot initial, Map<String, Boolean> switchOpen, Map<String, Integer> pstTap, Map<String, Double> generatorTargetP,
                                 Map<String, Double> loadP0, Map<String, Double> boundaryLineP0, Map<String, Integer> shuntSectionCount,
                                 Map<String, boolean[]> terminalsConnected) {
        this.initial = initial;
        this.switchOpen = switchOpen;
        this.pstTap = pstTap;
        this.generatorTargetP = generatorTargetP;
        this.loadP0 = loadP0;
        this.boundaryLineP0 = boundaryLineP0;
        this.shuntSectionCount = shuntSectionCount;
        this.terminalsConnected = terminalsConnected;
    }

    /**
     * State which knows no element: any question about a network action fails. To be used when the network actions
     * are not needed.
     */
    static NetworkElementsState empty() {
        return new NetworkElementsState(
            new Snapshot(Set.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of()),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    /**
     * Reads in the network the state of the elements targeted by the remedial actions of the CRAC. This must only be
     * used on a network whose state is known, i.e. the initial network of the RAO.
     */
    static NetworkElementsState fromNetwork(Network network, Crac crac) {
        Snapshot snapshot = new Snapshot(new HashSet<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(),
            new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashSet<>());
        for (NetworkAction networkAction : crac.getNetworkActions()) {
            for (Action action : networkAction.getElementaryActions()) {
                switch (action) {
                    case SwitchAction switchAction -> readSwitch(network, switchAction.getSwitchId(), snapshot);
                    case SwitchPair switchPair -> {
                        readSwitch(network, switchPair.getSwitchToOpenId(), snapshot);
                        readSwitch(network, switchPair.getSwitchToCloseId(), snapshot);
                    }
                    case PhaseTapChangerTapPositionAction tapAction -> readPst(network, tapAction.getTransformerId(), snapshot);
                    case GeneratorAction generatorAction -> readInjection(network, generatorAction.getGeneratorId(), snapshot);
                    case LoadAction loadAction -> readInjection(network, loadAction.getLoadId(), snapshot);
                    case BoundaryLineAction boundaryLineAction -> readBoundaryLine(network, boundaryLineAction.getBoundaryLineId(), snapshot);
                    case ShuntCompensatorPositionAction shuntAction -> readShunt(network, shuntAction.getShuntCompensatorId(), snapshot);
                    case HvdcAction hvdcAction -> readHvdcLine(network, hvdcAction.getHvdcId(), snapshot);
                    case TerminalsConnectionAction terminalsAction -> readTerminals(network, terminalsAction.getElementId(), snapshot);
                    default -> {
                        // nothing to read for the other actions
                    }
                }
            }
        }
        for (RangeAction<?> rangeAction : crac.getRangeActions()) {
            if (rangeAction instanceof PstRangeAction pstRangeAction) {
                readPst(network, pstRangeAction.getNetworkElementId(), snapshot);
            } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
                injectionRangeAction.getInjectionDistributionKeysIds().keySet().forEach(injectionId -> readInjection(network, injectionId, snapshot));
            }
        }
        return new NetworkElementsState(snapshot, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    private static void readSwitch(Network network, String switchId, Snapshot snapshot) {
        snapshot.knownElements.add(switchId);
        Switch aSwitch = network.getSwitch(switchId);
        if (aSwitch != null) {
            snapshot.switchOpen.put(switchId, aSwitch.isOpen());
        }
    }

    private static void readPst(Network network, String transformerId, Snapshot snapshot) {
        snapshot.knownElements.add(transformerId);
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer(transformerId);
        if (transformer != null && transformer.hasPhaseTapChanger()) {
            snapshot.pstTap.put(transformerId, transformer.getPhaseTapChanger().getTapPosition());
            snapshot.pstTapRange.put(transformerId, new int[] {transformer.getPhaseTapChanger().getLowTapPosition(), transformer.getPhaseTapChanger().getHighTapPosition()});
        }
    }

    private static void readInjection(Network network, String injectionId, Snapshot snapshot) {
        snapshot.knownElements.add(injectionId);
        Generator generator = network.getGenerator(injectionId);
        if (generator != null) {
            snapshot.generatorTargetP.put(injectionId, generator.getTargetP());
        }
        Load load = network.getLoad(injectionId);
        if (load != null) {
            snapshot.loadP0.put(injectionId, load.getP0());
        }
    }

    private static void readBoundaryLine(Network network, String boundaryLineId, Snapshot snapshot) {
        snapshot.knownElements.add(boundaryLineId);
        BoundaryLine boundaryLine = network.getBoundaryLine(boundaryLineId);
        if (boundaryLine != null) {
            snapshot.boundaryLineP0.put(boundaryLineId, boundaryLine.getP0());
        }
    }

    private static void readShunt(Network network, String shuntId, Snapshot snapshot) {
        snapshot.knownElements.add(shuntId);
        ShuntCompensator shunt = network.getShuntCompensator(shuntId);
        if (shunt != null) {
            snapshot.shuntSectionCount.put(shuntId, shunt.getSectionCount());
            snapshot.shuntMaximumSectionCount.put(shuntId, shunt.getMaximumSectionCount());
        }
    }

    private static void readHvdcLine(Network network, String hvdcLineId, Snapshot snapshot) {
        snapshot.knownElements.add(hvdcLineId);
        HvdcLine hvdcLine = network.getHvdcLine(hvdcLineId);
        if (hvdcLine != null) {
            snapshot.hvdcLineWithAcEmulationControl.put(hvdcLineId, hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class) != null);
        }
    }

    /**
     * Reads the connection of the terminals of an element, in the order used by the connection modifications of
     * powsybl-core. The connection of a terminal can only be tracked in a bus/breaker voltage level, where it is a
     * mere attribute: in a node/breaker voltage level it results from a topological computation.
     */
    private static void readTerminals(Network network, String elementId, Snapshot snapshot) {
        snapshot.knownElements.add(elementId);
        List<? extends Terminal> terminals = switch (network.getIdentifiable(elementId)) {
            case Connectable<?> connectable -> connectable.getTerminals();
            case TieLine tieLine -> List.of(tieLine.getTerminal1(), tieLine.getTerminal2());
            case HvdcLine hvdcLine -> List.of(hvdcLine.getConverterStation1().getTerminal(), hvdcLine.getConverterStation2().getTerminal());
            case null, default -> null;
        };
        if (terminals != null) {
            boolean[] connected = new boolean[terminals.size()];
            for (int i = 0; i < connected.length; i++) {
                connected[i] = terminals.get(i).isConnected();
                if (terminals.get(i).getVoltageLevel().getTopologyKind() != TopologyKind.BUS_BREAKER) {
                    snapshot.elementsWithNodeBreakerTerminals.add(elementId);
                }
            }
            snapshot.terminalsConnected.put(elementId, connected);
        }
    }

    // ----- current values

    private <T> T getValue(String elementId, Map<String, T> modifiedValues, Map<String, T> initialValues) {
        if (!initial.knownElements.contains(elementId)) {
            throw new OpenRaoException(String.format("The state of network element %s is unknown: it is not targeted by any remedial action of the CRAC the network state was built with", elementId));
        }
        T value = modifiedValues.get(elementId);
        return value != null ? value : initialValues.get(elementId);
    }

    /**
     * @return whether the switch is open, null if it does not exist
     */
    Boolean isSwitchOpen(String switchId) {
        return getValue(switchId, switchOpen, initial.switchOpen);
    }

    /**
     * @return the tap of the PST, null if it does not exist
     */
    Integer getPstTap(String transformerId) {
        return getValue(transformerId, pstTap, initial.pstTap);
    }

    /**
     * @return the target P of the generator, null if it does not exist
     */
    Double getGeneratorTargetP(String generatorId) {
        return getValue(generatorId, generatorTargetP, initial.generatorTargetP);
    }

    /**
     * @return the P0 of the load, null if it does not exist
     */
    Double getLoadP0(String loadId) {
        return getValue(loadId, loadP0, initial.loadP0);
    }

    // ----- impact of the network actions

    /**
     * Whether the impact or the applicability of the network action depends on a topological computation, in which
     * case it cannot be evaluated by this object: this is the case of the connection or disconnection of an element
     * with a terminal in a node/breaker voltage level.
     */
    boolean requiresTopologicalComputation(NetworkAction networkAction) {
        return networkAction.getElementaryActions().stream().anyMatch(this::requiresTopologicalComputation);
    }

    boolean requiresTopologicalComputation(Action action) {
        return action instanceof TerminalsConnectionAction terminalsAction && initial.elementsWithNodeBreakerTerminals.contains(terminalsAction.getElementId());
    }

    /**
     * Same as {@code NetworkAction::hasImpactOnNetwork}, without reading the network
     */
    boolean hasImpact(NetworkAction networkAction, Set<String> hvdcLinesInAcEmulation) {
        return networkAction.getElementaryActions().stream().anyMatch(action -> hasImpact(action, hvdcLinesInAcEmulation));
    }

    /**
     * Whether an elementary action would modify the network
     */
    boolean hasImpact(Action action, Set<String> hvdcLinesInAcEmulation) {
        if (action instanceof SwitchPair switchPair) {
            Boolean toOpenIsOpen = isSwitchOpen(switchPair.getSwitchToOpenId());
            Boolean toCloseIsOpen = isSwitchOpen(switchPair.getSwitchToCloseId());
            // a switch pair on a missing switch cannot be applied: it has no impact
            return toOpenIsOpen != null && toCloseIsOpen != null && (!toOpenIsOpen || toCloseIsOpen);
        }
        return getImpact(action, hvdcLinesInAcEmulation) == NetworkModificationImpact.HAS_IMPACT_ON_NETWORK;
    }

    /**
     * Same as {@code NetworkAction::canBeApplied}, without reading the network
     */
    boolean canBeApplied(NetworkAction networkAction, Set<String> hvdcLinesInAcEmulation) {
        return networkAction.getElementaryActions().stream().allMatch(action -> {
            if (action instanceof SwitchPair switchPair) {
                Boolean toOpenIsOpen = isSwitchOpen(switchPair.getSwitchToOpenId());
                Boolean toCloseIsOpen = isSwitchOpen(switchPair.getSwitchToCloseId());
                checkSwitchPair(switchPair, toOpenIsOpen, toCloseIsOpen);
                // It is only applicable if, initially, one switch was closed and the other was open.
                return !toOpenIsOpen.equals(toCloseIsOpen);
            }
            return getImpact(action, hvdcLinesInAcEmulation) != NetworkModificationImpact.CANNOT_BE_APPLIED;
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
    private NetworkModificationImpact getImpact(Action action, Set<String> hvdcLinesInAcEmulation) {
        return switch (action) {
            case SwitchAction switchAction -> {
                Boolean open = isSwitchOpen(switchAction.getSwitchId());
                yield impact(open == null, open != null && open == switchAction.isOpen());
            }
            case TerminalsConnectionAction terminalsAction -> getImpact(terminalsAction);
            case PhaseTapChangerTapPositionAction tapAction -> getImpact(tapAction);
            case GeneratorAction generatorAction -> getImpact(generatorAction);
            case LoadAction loadAction -> {
                checkSupported(action, loadAction.getReactivePowerValue().isEmpty());
                yield getActivePowerImpact(getLoadP0(loadAction.getLoadId()), loadAction.getActivePowerValue().orElse(Double.NaN), loadAction.isRelativeValue());
            }
            case BoundaryLineAction boundaryLineAction -> {
                checkSupported(action, boundaryLineAction.getReactivePowerValue().isEmpty());
                yield getActivePowerImpact(getValue(boundaryLineAction.getBoundaryLineId(), boundaryLineP0, initial.boundaryLineP0),
                    boundaryLineAction.getActivePowerValue().orElse(Double.NaN), boundaryLineAction.isRelativeValue());
            }
            case ShuntCompensatorPositionAction shuntAction -> {
                Integer sectionCount = getValue(shuntAction.getShuntCompensatorId(), shuntSectionCount, initial.shuntSectionCount);
                yield impact(sectionCount == null || shuntAction.getSectionCount() > initial.shuntMaximumSectionCount.get(shuntAction.getShuntCompensatorId()) || shuntAction.getSectionCount() < 0,
                    sectionCount != null && sectionCount == shuntAction.getSectionCount());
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
        int[] tapRange = initial.pstTapRange.get(tapAction.getTransformerId());
        int newTap = tapAction.getTapPosition() + (tapAction.isRelativeValue() ? tap : 0);
        return impact(newTap < tapRange[0] || newTap > tapRange[1], newTap == tap);
    }

    /**
     * Mirrors {@code AbstractConnectDisconnectModification::hasImpactOnNetwork}
     */
    private NetworkModificationImpact getImpact(TerminalsConnectionAction terminalsAction) {
        if (requiresTopologicalComputation(terminalsAction)) {
            throw new OpenRaoException(String.format("Unable to evaluate the impact of action %s without a topological computation: element %s has a terminal in a node/breaker voltage level",
                terminalsAction.getId(), terminalsAction.getElementId()));
        }
        boolean[] connected = getValue(terminalsAction.getElementId(), terminalsConnected, initial.terminalsConnected);
        int sideIndex = terminalsAction.getSide().map(side -> side.getNum() - 1).orElse(-1);
        if (connected == null || sideIndex >= connected.length) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        boolean connecting = !terminalsAction.isOpen();
        boolean noImpact = true;
        for (int i = 0; i < connected.length; i++) {
            if ((sideIndex == -1 || sideIndex == i) && connected[i] != connecting) {
                noImpact = false;
            }
        }
        return impact(false, noImpact);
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
        Boolean withAcEmulationControl = getValue(hvdcAction.getHvdcId(), Map.of(), initial.hvdcLineWithAcEmulationControl);
        if (withAcEmulationControl == null) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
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
        private final Map<String, boolean[]> newTerminalsConnected = new HashMap<>(terminalsConnected);

        private NetworkElementsState build() {
            return new NetworkElementsState(initial, newSwitchOpen, newPstTap, newGeneratorTargetP, newLoadP0, newBoundaryLineP0, newShuntSectionCount, newTerminalsConnected);
        }
    }

    /**
     * State once the network action is applied. As {@code NetworkAction::apply}, nothing is applied if the network
     * action cannot be applied. The AC emulation of the HVDC lines is not tracked here.
     *
     * @return the new state, and the ids of the PSTs and injections whose value has been modified
     */
    NetworkElementsState withNetworkAction(NetworkAction networkAction, Set<String> hvdcLinesInAcEmulation, Set<String> modifiedElements) {
        // the applicability of a network action which requires a topological computation is unknown: it is supposed
        // to be applicable, its connection actions being ignored
        if (networkAction.getElementaryActions().stream().noneMatch(this::isTracked)
            || !requiresTopologicalComputation(networkAction) && !canBeApplied(networkAction, hvdcLinesInAcEmulation)) {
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
                    int currentTap = builder.newPstTap.getOrDefault(tapAction.getTransformerId(), initial.pstTap.get(tapAction.getTransformerId()));
                    builder.newPstTap.put(tapAction.getTransformerId(), tapAction.getTapPosition() + (tapAction.isRelativeValue() ? currentTap : 0));
                    modifiedElements.add(tapAction.getTransformerId());
                }
                case GeneratorAction generatorAction -> generatorAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = builder.newGeneratorTargetP.getOrDefault(generatorAction.getGeneratorId(), initial.generatorTargetP.get(generatorAction.getGeneratorId()));
                    builder.newGeneratorTargetP.put(generatorAction.getGeneratorId(), value + (generatorAction.isActivePowerRelativeValue().orElse(false) ? currentValue : 0));
                    modifiedElements.add(generatorAction.getGeneratorId());
                });
                case LoadAction loadAction -> loadAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = builder.newLoadP0.getOrDefault(loadAction.getLoadId(), initial.loadP0.get(loadAction.getLoadId()));
                    builder.newLoadP0.put(loadAction.getLoadId(), value + (loadAction.isRelativeValue() ? currentValue : 0));
                    modifiedElements.add(loadAction.getLoadId());
                });
                case BoundaryLineAction boundaryLineAction -> boundaryLineAction.getActivePowerValue().ifPresent(value -> {
                    double currentValue = builder.newBoundaryLineP0.getOrDefault(boundaryLineAction.getBoundaryLineId(), initial.boundaryLineP0.get(boundaryLineAction.getBoundaryLineId()));
                    builder.newBoundaryLineP0.put(boundaryLineAction.getBoundaryLineId(), value + (boundaryLineAction.isRelativeValue() ? currentValue : 0));
                });
                case ShuntCompensatorPositionAction shuntAction -> builder.newShuntSectionCount.put(shuntAction.getShuntCompensatorId(), shuntAction.getSectionCount());
                case TerminalsConnectionAction terminalsAction when isTracked(terminalsAction) -> {
                    boolean[] connected = builder.newTerminalsConnected.getOrDefault(terminalsAction.getElementId(), initial.terminalsConnected.get(terminalsAction.getElementId())).clone();
                    int sideIndex = terminalsAction.getSide().map(side -> side.getNum() - 1).orElse(-1);
                    for (int i = 0; i < connected.length; i++) {
                        if (sideIndex == -1 || sideIndex == i) {
                            connected[i] = !terminalsAction.isOpen();
                        }
                    }
                    builder.newTerminalsConnected.put(terminalsAction.getElementId(), connected);
                }
                default -> {
                    // HVDC actions and connection actions which require a topological computation: nothing is tracked here
                }
            }
        }
        return builder.build();
    }

    private boolean isTracked(Action action) {
        return !(action instanceof HvdcAction) && !requiresTopologicalComputation(action);
    }

    /**
     * Whether no element is tracked
     */
    boolean isEmpty() {
        return initial.knownElements.isEmpty();
    }

    /**
     * State once the set-points of the range actions are applied
     */
    NetworkElementsState withSetpoints(Map<RangeAction<?>, Double> setpoints) {
        if (isEmpty()) {
            return this;
        }
        Builder builder = new Builder();
        setpoints.forEach((rangeAction, setpoint) -> {
            if (rangeAction instanceof PstRangeAction pstRangeAction && initial.pstTap.containsKey(pstRangeAction.getNetworkElementId())) {
                builder.newPstTap.put(pstRangeAction.getNetworkElementId(), pstRangeAction.convertAngleToTap(setpoint));
            } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
                injectionRangeAction.getInjectionDistributionKeysIds().forEach((injectionId, key) -> {
                    // same convention as InjectionRangeAction::apply
                    if (initial.generatorTargetP.containsKey(injectionId)) {
                        builder.newGeneratorTargetP.put(injectionId, setpoint * key);
                    } else if (initial.loadP0.containsKey(injectionId)) {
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
