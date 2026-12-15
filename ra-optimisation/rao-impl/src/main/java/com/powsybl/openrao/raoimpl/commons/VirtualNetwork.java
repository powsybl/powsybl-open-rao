/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.ComponentConstants;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.util.HypotheticalTopology;
import com.powsybl.iidm.network.util.TopologyHypothesis;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import com.powsybl.openrao.sensitivityanalysis.HvdcLinesState;
import com.powsybl.openrao.sensitivityanalysis.NetworkConnectivity;
import com.powsybl.openrao.sensitivityanalysis.SimulatedRemedialActions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A network on which remedial actions are applied without modifying it: the base network, which the RAO never
 * modifies nor copies and which therefore stays in its initial state, and what the remedial actions applied since
 * then have changed (see {@link NetworkDelta}).
 * <p>
 * The values which have not been changed are read in the base network, and what depends on the topology (connection
 * of the network elements) is evaluated by powsybl-core on the base network, whatever the kind of topology of its
 * voltage levels. The base network must not be modified as long as this object, or one deduced from it, is used.
 * <p>
 * The remedial actions are never applied on the base network: the computations run on it have to simulate them (see
 * {@link #getSimulatedRemedialActions}).
 * This object is immutable: applying remedial actions returns a new virtual network.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class VirtualNetwork {

    private final Network baseNetwork;
    // what the remedial actions have changed in the base network
    private final NetworkDelta delta;
    // state of the HVDC lines in the base network (AC emulation and converters mode)
    private final HvdcLinesState baseHvdcLinesState;
    // set-points of the range actions
    private final RangeActionSetpointResult setpoints;
    // set-points held by the base network: the set-points which differ have to be simulated by the computations
    private final RangeActionSetpointResult baseSetpoints;
    // network actions applied on the base network, in the order of their application
    private final List<NetworkAction> appliedNetworkActions;
    // topology of the base network with the changes of the delta, computed on demand
    private volatile HypotheticalTopology topology;

    private VirtualNetwork(Network baseNetwork, NetworkDelta delta, HvdcLinesState baseHvdcLinesState, RangeActionSetpointResult setpoints,
                           RangeActionSetpointResult baseSetpoints, List<NetworkAction> appliedNetworkActions, HypotheticalTopology topology) {
        this.baseNetwork = baseNetwork;
        this.delta = delta;
        this.baseHvdcLinesState = baseHvdcLinesState;
        this.setpoints = setpoints;
        this.baseSetpoints = baseSetpoints;
        this.appliedNetworkActions = appliedNetworkActions;
        this.topology = topology;
    }

    /**
     * Takes the network as base network, without any remedial action applied on it. No copy is made: the network
     * must not be modified afterwards.
     *
     * @param crac      the CRAC whose HVDC range actions give the set-point of the lines operated in AC emulation
     * @param setpoints set-points of the range actions in this network
     */
    public static VirtualNetwork fromNetwork(Network network, Crac crac, RangeActionSetpointResult setpoints) {
        return new VirtualNetwork(Objects.requireNonNull(network), NetworkDelta.EMPTY, readHvdcLinesState(network, crac.getHvdcRangeActions()), setpoints, setpoints, List.of(), null);
    }

    /**
     * Same as {@link #fromNetwork(Network, Crac, RangeActionSetpointResult)}, the HVDC range actions being the ones
     * which have a set-point.
     */
    public static VirtualNetwork fromNetwork(Network network, RangeActionSetpointResult setpoints) {
        Set<HvdcRangeAction> hvdcRangeActions = new HashSet<>();
        setpoints.getRangeActions().forEach(rangeAction -> {
            if (rangeAction instanceof HvdcRangeAction hvdcRangeAction) {
                hvdcRangeActions.add(hvdcRangeAction);
            }
        });
        return new VirtualNetwork(Objects.requireNonNull(network), NetworkDelta.EMPTY, readHvdcLinesState(network, hvdcRangeActions), setpoints, setpoints, List.of(), null);
    }

    /**
     * State of the HVDC lines of the network. The network is never modified: the active power that the lines operated
     * in AC emulation have at the beginning of the RAO is not written in it, it is the set-point of their range
     * actions. It is the set-point the lines are operated at once their AC emulation is deactivated.
     */
    private static HvdcLinesState readHvdcLinesState(Network network, Collection<HvdcRangeAction> hvdcRangeActions) {
        HvdcLinesState hvdcLinesState = HvdcLinesState.fromNetwork(network);
        Map<String, Double> acEmulationSetpoints = new HashMap<>();
        for (HvdcRangeAction hvdcRangeAction : hvdcRangeActions) {
            if (hvdcLinesState.isInAcEmulation(hvdcRangeAction.getNetworkElementId())) {
                acEmulationSetpoints.put(hvdcRangeAction.getNetworkElementId(), hvdcRangeAction.getCurrentSetpoint(network));
            }
        }
        return acEmulationSetpoints.isEmpty() ? hvdcLinesState : hvdcLinesState.withAcEmulationSetpoints(acEmulationSetpoints);
    }

    /**
     * The network on which the remedial actions of this virtual network would be applied. It is never modified.
     */
    public Network getBaseNetwork() {
        return baseNetwork;
    }

    NetworkDelta getDelta() {
        return delta;
    }

    // ----- application of the remedial actions

    /**
     * The network once the network actions are applied, in the given order. As on a network, a network action which
     * cannot be applied has no effect. The network actions are not applied on the base network: the computations
     * run on it have to simulate them (see {@link #getSimulatedRemedialActions}).
     * <p>
     * The set-points of the range actions acting on a PST or an injection modified by a network action are updated.
     */
    public VirtualNetwork withNetworkActions(Collection<NetworkAction> networkActions) {
        if (networkActions.isEmpty()) {
            return this;
        }
        List<NetworkAction> newAppliedNetworkActions = new ArrayList<>(appliedNetworkActions);
        VirtualNetwork newNetwork = this;
        Set<String> modifiedElements = new HashSet<>();
        for (NetworkAction networkAction : networkActions) {
            // as on a network, a network action which cannot be applied changes nothing
            if (VirtualNetworkActions.canBeApplied(networkAction, newNetwork)) {
                newNetwork = newNetwork.withDelta(VirtualNetworkActions.apply(networkAction, newNetwork, modifiedElements));
            }
            newAppliedNetworkActions.add(networkAction);
        }
        RangeActionSetpointResult newSetpoints = setpoints;
        if (!modifiedElements.isEmpty()) {
            Map<RangeAction<?>, Double> modifiedSetpoints = new HashMap<>();
            for (RangeAction<?> rangeAction : setpoints.getRangeActions()) {
                if (isTargetedBy(rangeAction, modifiedElements)) {
                    modifiedSetpoints.put(rangeAction, newNetwork.getSetpointOfNetworkElements(rangeAction));
                }
            }
            newSetpoints = RangeActionSetpointResultImpl.buildFromPreviousSetpoints(setpoints, modifiedSetpoints);
        }
        return new VirtualNetwork(baseNetwork, newNetwork.delta, baseHvdcLinesState, newSetpoints, baseSetpoints, newAppliedNetworkActions, newNetwork.topology);
    }

    private VirtualNetwork withDelta(NetworkDelta newDelta) {
        // the topology which has been computed is kept as long as the delta does not change it
        return new VirtualNetwork(baseNetwork, newDelta, baseHvdcLinesState, setpoints, baseSetpoints, appliedNetworkActions,
            newDelta.hasSameTopologyAs(delta) ? topology : null);
    }

    /**
     * The network once the set-points are applied. A range action which is not in {@code newSetpoints} keeps its
     * set-point, unless it acts on the same network elements as a range action of {@code newSetpoints}.
     */
    public VirtualNetwork withSetpoints(Map<RangeAction<?>, Double> newSetpoints) {
        if (newSetpoints.isEmpty()) {
            return this;
        }
        NetworkDelta.Builder builder = delta.toBuilder();
        newSetpoints.forEach((rangeAction, setpoint) -> {
            if (rangeAction instanceof PstRangeAction pstRangeAction && getPhaseTapChanger(pstRangeAction.getNetworkElementId()) != null) {
                builder.setPstTap(pstRangeAction.getNetworkElementId(), pstRangeAction.convertAngleToTap(setpoint));
            } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
                injectionRangeAction.getInjectionDistributionKeysIds().forEach((injectionId, key) -> {
                    // same convention as InjectionRangeAction::apply
                    if (baseNetwork.getGenerator(injectionId) != null) {
                        builder.setGeneratorTargetP(injectionId, setpoint * key);
                    } else if (baseNetwork.getLoad(injectionId) != null) {
                        builder.setLoadP0(injectionId, -setpoint * key);
                    }
                });
            }
        });
        // the set-points do not change the topology
        return new VirtualNetwork(baseNetwork, builder.build(), baseHvdcLinesState, RangeActionSetpointResultImpl.buildFromPreviousSetpoints(setpoints, newSetpoints),
            baseSetpoints, appliedNetworkActions, topology);
    }

    /**
     * The network once the remedial actions of an optimization result are applied on a given state, in the order
     * they would be applied on a network: the activated network actions, then the optimized set-points of the range
     * actions activated on this state.
     */
    public VirtualNetwork withOptimizationResult(OptimizationResult optimizationResult, State state) {
        Map<RangeAction<?>, Double> activatedSetpoints = new HashMap<>();
        optimizationResult.getActivatedRangeActions(state).forEach(rangeAction -> activatedSetpoints.put(rangeAction, optimizationResult.getOptimizedSetpoint(rangeAction, state)));
        return withNetworkActions(optimizationResult.getActivatedNetworkActions()).withSetpoints(activatedSetpoints);
    }

    /**
     * Remedial actions of this network, which are not applied on the base network: the network actions, and the
     * set-points which differ from the ones held by the base network.
     */
    public SimulatedRemedialActions getSimulatedRemedialActions() {
        Map<RangeAction<?>, Double> simulatedSetpoints = new HashMap<>();
        for (RangeAction<?> rangeAction : setpoints.getRangeActions()) {
            double setpoint = setpoints.getSetpoint(rangeAction);
            if (Math.abs(setpoint - baseSetpoints.getSetpoint(rangeAction)) > 1e-6) {
                simulatedSetpoints.put(rangeAction, setpoint);
            }
        }
        if (appliedNetworkActions.isEmpty() && simulatedSetpoints.isEmpty()) {
            return SimulatedRemedialActions.none();
        }
        return new SimulatedRemedialActions(appliedNetworkActions, simulatedSetpoints, baseHvdcLinesState.acEmulationSetpoints());
    }

    public List<NetworkAction> getAppliedNetworkActions() {
        return appliedNetworkActions;
    }

    // ----- network actions

    /**
     * Whether the network action would modify the network. Same as {@code NetworkAction::hasImpactOnNetwork}.
     */
    public boolean hasImpact(NetworkAction networkAction) {
        return VirtualNetworkActions.hasImpact(networkAction, this);
    }

    /**
     * Whether an elementary action would modify the network
     */
    public boolean hasImpact(Action elementaryAction) {
        return VirtualNetworkActions.hasImpact(elementaryAction, this);
    }

    /**
     * Whether the network action can be applied. Same as {@code NetworkAction::canBeApplied}.
     */
    public boolean canBeApplied(NetworkAction networkAction) {
        return VirtualNetworkActions.canBeApplied(networkAction, this);
    }

    // ----- range actions

    /**
     * Set-points of all the range actions
     */
    public RangeActionSetpointResult getSetpoints() {
        return setpoints;
    }

    /**
     * Set-points of the given range actions
     */
    public RangeActionSetpointResult getSetpoints(Set<RangeAction<?>> rangeActions) {
        return RangeActionSetpointResultImpl.buildFromPreviousSetpoints(rangeActions, setpoints, Map.of());
    }

    public double getSetpoint(RangeAction<?> rangeAction) {
        return getSetpoints(Set.of(rangeAction)).getSetpoint(rangeAction);
    }

    /**
     * Whether the HVDC line of the range action is operated in AC emulation (in which case its set-point cannot be
     * optimized)
     */
    public boolean isInAcEmulation(HvdcRangeAction hvdcRangeAction) {
        return isInAcEmulation(hvdcRangeAction.getNetworkElementId());
    }

    /**
     * Set-point of a range action deduced from the values of its network elements, as {@code RangeAction::getCurrentSetpoint}
     * would read it in a network. Only for PST and injection range actions.
     */
    private double getSetpointOfNetworkElements(RangeAction<?> rangeAction) {
        if (rangeAction instanceof PstRangeAction pstRangeAction) {
            return pstRangeAction.convertTapToAngle(getPstTap(pstRangeAction.getNetworkElementId()));
        } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
            // same computation as IidmInjectionHelper::getCurrentSetpoint
            double[] injectionSetpoints = injectionRangeAction.getInjectionDistributionKeysIds().entrySet().stream()
                .mapToDouble(entry -> {
                    Double targetP = getGeneratorTargetP(entry.getKey());
                    return targetP != null ? targetP / entry.getValue() : -getLoadP0(entry.getKey()) / entry.getValue();
                })
                .sorted()
                .toArray();
            if (injectionSetpoints.length > 1 && Math.abs(injectionSetpoints[0] - injectionSetpoints[injectionSetpoints.length - 1]) >= 1) {
                throw new OpenRaoException("Cannot evaluate reference setpoint of InjectionRangeAction, as the injections are not distributed according to their key");
            }
            return injectionSetpoints[0];
        }
        throw new OpenRaoException(String.format("The set-point of range action %s cannot be deduced from the values of its network elements", rangeAction.getId()));
    }

    private static boolean isTargetedBy(RangeAction<?> rangeAction, Set<String> elements) {
        if (rangeAction instanceof PstRangeAction pstRangeAction) {
            return elements.contains(pstRangeAction.getNetworkElementId());
        } else if (rangeAction instanceof InjectionRangeAction injectionRangeAction) {
            return injectionRangeAction.getInjectionDistributionKeysIds().keySet().stream().anyMatch(elements::contains);
        }
        return false;
    }

    // ----- values of the network elements: the one of the delta if any, the one of the base network otherwise

    private PhaseTapChanger getPhaseTapChanger(String transformerId) {
        TwoWindingsTransformer transformer = baseNetwork.getTwoWindingsTransformer(transformerId);
        return transformer != null ? transformer.getPhaseTapChanger() : null;
    }

    /**
     * @return whether the switch is open, null if it does not exist
     */
    Boolean isSwitchOpen(String switchId) {
        Boolean open = delta.getSwitchOpen(switchId);
        if (open != null) {
            return open;
        }
        Switch aSwitch = baseNetwork.getSwitch(switchId);
        return aSwitch != null ? aSwitch.isOpen() : null;
    }

    /**
     * @return the tap of the PST, null if it does not exist
     */
    Integer getPstTap(String transformerId) {
        Integer tap = delta.getPstTap(transformerId);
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
        Double targetP = delta.getGeneratorTargetP(generatorId);
        if (targetP != null) {
            return targetP;
        }
        Generator generator = baseNetwork.getGenerator(generatorId);
        return generator != null ? generator.getTargetP() : null;
    }

    /**
     * @return the P0 of the load, null if it does not exist
     */
    Double getLoadP0(String loadId) {
        Double p0 = delta.getLoadP0(loadId);
        if (p0 != null) {
            return p0;
        }
        Load load = baseNetwork.getLoad(loadId);
        return load != null ? load.getP0() : null;
    }

    /**
     * @return the P0 of the boundary line, null if it does not exist
     */
    Double getBoundaryLineP0(String boundaryLineId) {
        Double p0 = delta.getBoundaryLineP0(boundaryLineId);
        if (p0 != null) {
            return p0;
        }
        BoundaryLine boundaryLine = baseNetwork.getBoundaryLine(boundaryLineId);
        return boundaryLine != null ? boundaryLine.getP0() : null;
    }

    /**
     * @return the section count of the shunt compensator, null if it does not exist
     */
    Integer getShuntSectionCount(String shuntCompensatorId) {
        Integer sectionCount = delta.getShuntSectionCount(shuntCompensatorId);
        if (sectionCount != null) {
            return sectionCount;
        }
        ShuntCompensator shunt = baseNetwork.getShuntCompensator(shuntCompensatorId);
        return shunt != null ? shunt.getSectionCount() : null;
    }

    /**
     * Whether the HVDC line is operated in AC emulation
     */
    boolean isInAcEmulation(String hvdcLineId) {
        Boolean enabled = delta.getHvdcAcEmulation(hvdcLineId);
        return enabled != null ? enabled : baseHvdcLinesState.isInAcEmulation(hvdcLineId);
    }

    // ----- topology

    /**
     * The topology of the base network once the changes of the delta are applied
     */
    HypotheticalTopology getTopology() {
        HypotheticalTopology result = topology;
        if (result == null) {
            result = HypotheticalTopology.compute(baseNetwork, newHypothesisBuilder().build());
            topology = result;
        }
        return result;
    }

    /**
     * The topological changes of the delta, as a hypothesis on the base network
     */
    private TopologyHypothesis.Builder newHypothesisBuilder() {
        TopologyHypothesis.Builder builder = TopologyHypothesis.builder();
        delta.getSwitchOpen().forEach((switchId, open) -> {
            if (baseNetwork.getSwitch(switchId) != null) {
                builder.withSwitchOpen(switchId, open);
            }
        });
        delta.getConnectionChanges().forEach(change -> {
            List<Terminal> terminals = TopologyHypotheses.getTerminals(baseNetwork, change.elementId(), change.side());
            if (!terminals.isEmpty()) {
                builder.withTerminalsConnected(terminals, change.connect(), TopologyHypotheses.getOperableSwitches(change.connect()));
            }
        });
        return builder;
    }

    /**
     * Number of connected components of the network, followed by a contingency if any. It is computed on the base
     * network, without modifying it.
     *
     * @throws OpenRaoException if the contingency cannot be applied on the network
     */
    public int getConnectedComponentCount(Optional<Contingency> contingency) {
        if (contingency.isEmpty()) {
            return getTopology().getConnectedComponentCount();
        }
        TopologyHypothesis.Builder builder = newHypothesisBuilder();
        TopologyHypotheses.addContingency(baseNetwork, contingency.get(), builder);
        return HypotheticalTopology.compute(baseNetwork, builder.build()).getConnectedComponentCount();
    }

    /**
     * Number of buses of the main connected component of the network
     */
    public int getMainConnectedComponentSize() {
        return getTopology().getConnectedComponentSize(ComponentConstants.MAIN_NUM);
    }

    private List<? extends Terminal> getTerminals(String networkElementId) {
        Identifiable<?> identifiable = baseNetwork.getIdentifiable(networkElementId);
        return identifiable instanceof Connectable<?> connectable ? connectable.getTerminals() : List.of();
    }

    /**
     * Connection of the network elements, to be given to the sensitivity analyses
     */
    public NetworkConnectivity getNetworkConnectivity() {
        return new Connectivity(this);
    }

    private record Connectivity(VirtualNetwork network) implements NetworkConnectivity {
        @Override
        public boolean isConnected(String networkElementId) {
            // true for an element without terminal
            HypotheticalTopology topology = network.getTopology();
            return network.getTerminals(networkElementId).stream().allMatch(topology::isConnected);
        }

        @Override
        public boolean isConnectedToMainSynchronousComponent(String networkElementId) {
            HypotheticalTopology topology = network.getTopology();
            return network.getTerminals(networkElementId).stream()
                .allMatch(terminal -> topology.isConnected(terminal) && topology.isInMainSynchronousComponent(terminal));
        }

        @Override
        public boolean isInMainConnectedComponent(String networkElementId) {
            HypotheticalTopology topology = network.getTopology();
            return network.getTerminals(networkElementId).stream().allMatch(topology::isInMainConnectedComponent);
        }

        @Override
        public NetworkConnectivity withNetworkActions(Collection<NetworkAction> networkActions) {
            return networkActions.isEmpty() ? this : new Connectivity(network.withNetworkActions(networkActions));
        }
    }

    // ----- HVDC lines

    /**
     * State of the HVDC lines, to be given to the sensitivity analyses.
     * <p>
     * The converters mode is the one held by the base network, which is never modified. The sensitivity provider
     * reads it in the network to orientate the sensitivities to the HVDC set-points, even when it simulates another
     * set-point.
     */
    public HvdcLinesState getHvdcLinesState() {
        Set<String> linesInAcEmulation = baseHvdcLinesState.linesInAcEmulation();
        if (!delta.getHvdcAcEmulation().isEmpty()) {
            linesInAcEmulation = new HashSet<>(linesInAcEmulation);
            for (Map.Entry<String, Boolean> e : delta.getHvdcAcEmulation().entrySet()) {
                if (Boolean.TRUE.equals(e.getValue())) {
                    linesInAcEmulation.add(e.getKey());
                } else {
                    linesInAcEmulation.remove(e.getKey());
                }
            }
        }
        return new HvdcLinesState(linesInAcEmulation, baseHvdcLinesState.linesWithInvertedConverters(), baseHvdcLinesState.acEmulationSetpoints());
    }
}
