/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.action.BoundaryLineActionBuilder;
import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.action.HvdcActionBuilder;
import com.powsybl.action.LoadActionBuilder;
import com.powsybl.action.PhaseTapChangerTapPositionActionBuilder;
import com.powsybl.action.ShuntCompensatorPositionActionBuilder;
import com.powsybl.action.SwitchActionBuilder;
import com.powsybl.action.TerminalsConnectionActionBuilder;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.ComponentConstants;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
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
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A network on which remedial actions are applied without modifying it: the base network, which the RAO never
 * modifies nor copies and which therefore stays in its initial state, and what the remedial actions applied since
 * then have changed (see {@link NetworkDelta}).
 * <p>
 * The values which have not been changed are read in the base network, and what depends on the topology (connection
 * of the network elements) is evaluated by powsybl-core on the base network, whatever the kind of topology of its
 * voltage levels. The base network must not be modified as long as this object, or one deduced from it, is used.
 * <p>
 * The remedial actions are never applied on the base network: the computations run on it have to simulate what
 * differs from it (see {@link #toActions}).
 * This object is immutable: applying remedial actions returns a new virtual network.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class VirtualNetwork {

    private static final double EPSILON = 1e-6;

    private final Network baseNetwork;
    // what the remedial actions have changed in the base network
    private final NetworkDelta delta;
    // topology of the base network with the changes of the delta, computed on demand
    private volatile HypotheticalTopology topology;

    private VirtualNetwork(Network baseNetwork, NetworkDelta delta, HypotheticalTopology topology) {
        this.baseNetwork = baseNetwork;
        this.delta = delta;
        this.topology = topology;
    }

    /**
     * Takes the network as base network, without any remedial action applied on it. No copy is made: the network
     * must not be modified afterwards.
     */
    public static VirtualNetwork of(Network network) {
        return of(network, List.of());
    }

    /**
     * @param crac the CRAC whose HVDC range actions give the set-point of the lines operated in AC emulation
     */
    public static VirtualNetwork of(Network network, Crac crac) {
        return of(network, crac.getHvdcRangeActions());
    }

    /**
     * The network is never modified: the active power that the HVDC lines operated in AC emulation have at the
     * beginning of the RAO is not written in it, it is the set-point of their range actions. It is the set-point the
     * lines are operated at once their AC emulation is deactivated: it is the only thing by which the virtual network
     * differs from its base network at the beginning.
     *
     * @param rangeActions the range actions, whose HVDC ones give the set-point of the lines operated in AC emulation
     */
    public static VirtualNetwork of(Network network, Collection<? extends RangeAction<?>> rangeActions) {
        Objects.requireNonNull(network);
        NetworkDelta.Builder builder = NetworkDelta.EMPTY.toBuilder();
        for (RangeAction<?> rangeAction : rangeActions) {
            if (rangeAction instanceof HvdcRangeAction hvdcRangeAction && isInAcEmulation(network, hvdcRangeAction.getNetworkElementId())) {
                builder.setHvdcSetpoint(hvdcRangeAction.getNetworkElementId(), hvdcRangeAction.getCurrentSetpoint(network));
            }
        }
        return new VirtualNetwork(network, builder.build(), null);
    }

    private static boolean isInAcEmulation(Network network, String hvdcLineId) {
        HvdcLine hvdcLine = network.getHvdcLine(hvdcLineId);
        if (hvdcLine == null) {
            return false;
        }
        HvdcAngleDroopActivePowerControl control = hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class);
        return control != null && control.isEnabled();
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
     * run on it have to simulate them (see {@link #toActions}).
     */
    public VirtualNetwork withNetworkActions(Collection<NetworkAction> networkActions) {
        VirtualNetwork newNetwork = this;
        for (NetworkAction networkAction : networkActions) {
            // as on a network, a network action which cannot be applied changes nothing
            if (VirtualNetworkActions.canBeApplied(networkAction, newNetwork)) {
                newNetwork = newNetwork.withDelta(VirtualNetworkActions.apply(networkAction, newNetwork));
            }
        }
        return newNetwork;
    }

    private VirtualNetwork withDelta(NetworkDelta newDelta) {
        // the topology which has been computed is kept as long as the delta does not change it
        return new VirtualNetwork(baseNetwork, newDelta, newDelta.hasSameTopologyAs(delta) ? topology : null);
    }

    /**
     * The network once the set-points of the range actions are applied on their network elements, as
     * {@code RangeAction::apply} would do on a network. A range action which does not act on a network element
     * changes nothing.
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
            } else if (rangeAction instanceof HvdcRangeAction hvdcRangeAction) {
                builder.setHvdcSetpoint(hvdcRangeAction.getNetworkElementId(), setpoint);
            }
        });
        return withDelta(builder.build());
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
     * What differs from the base network, as remedial actions which the computations run on the base network have to
     * simulate.
     */
    public SimulatedRemedialActions getSimulatedRemedialActions() {
        return SimulatedRemedialActions.ofActions(toActions());
    }

    /**
     * What differs from the base network, as powsybl actions to apply on it. A value which has been set to the one of
     * the base network gives no action.
     */
    public List<Action> toActions() {
        List<Action> actions = new ArrayList<>();
        delta.getSwitchOpen().forEach((switchId, open) -> {
            Switch aSwitch = baseNetwork.getSwitch(switchId);
            if (aSwitch != null && aSwitch.isOpen() != open) {
                actions.add(new SwitchActionBuilder().withId(switchId + (open ? "_open" : "_close")).withSwitchId(switchId).withOpen(open).build());
            }
        });
        // whether a connection changes something depends on the topology: it is left to the computation
        delta.getConnectionChanges().forEach(change -> {
            TerminalsConnectionActionBuilder builder = new TerminalsConnectionActionBuilder()
                .withId(change.elementId() + (change.side() != null ? "_" + change.side().name() : "") + (change.connect() ? "_close" : "_open"))
                .withNetworkElementId(change.elementId())
                .withOpen(!change.connect());
            if (change.side() != null) {
                builder.withSide(change.side());
            }
            actions.add(builder.build());
        });
        // sorted by id of network element, for the computations to be deterministic
        new TreeMap<>(delta.getPstTaps()).forEach((transformerId, tap) -> {
            PhaseTapChanger phaseTapChanger = getPhaseTapChanger(transformerId);
            if (phaseTapChanger != null && phaseTapChanger.getTapPosition() != tap) {
                actions.add(new PhaseTapChangerTapPositionActionBuilder().withId(transformerId + "_" + tap).withNetworkElementId(transformerId)
                    .withTapPosition(tap).withRelativeValue(false).build());
            }
        });
        new TreeMap<>(delta.getGeneratorTargetPs()).forEach((generatorId, targetP) -> {
            Generator generator = baseNetwork.getGenerator(generatorId);
            if (generator != null && Math.abs(generator.getTargetP() - targetP) > EPSILON) {
                actions.add(new GeneratorActionBuilder().withId(generatorId + "_" + targetP).withGeneratorId(generatorId)
                    .withActivePowerRelativeValue(false).withActivePowerValue(targetP).build());
            }
        });
        new TreeMap<>(delta.getLoadP0s()).forEach((loadId, p0) -> {
            Load load = baseNetwork.getLoad(loadId);
            if (load != null && Math.abs(load.getP0() - p0) > EPSILON) {
                actions.add(new LoadActionBuilder().withId(loadId + "_" + p0).withLoadId(loadId).withRelativeValue(false).withActivePowerValue(p0).build());
            }
        });
        new TreeMap<>(delta.getBoundaryLineP0s()).forEach((boundaryLineId, p0) -> {
            BoundaryLine boundaryLine = baseNetwork.getBoundaryLine(boundaryLineId);
            if (boundaryLine != null && Math.abs(boundaryLine.getP0() - p0) > EPSILON) {
                actions.add(new BoundaryLineActionBuilder().withId(boundaryLineId + "_" + p0).withBoundaryLineId(boundaryLineId).withRelativeValue(false)
                    .withActivePowerValue(p0).build());
            }
        });
        new TreeMap<>(delta.getShuntSectionCounts()).forEach((shuntId, sectionCount) -> {
            ShuntCompensator shunt = baseNetwork.getShuntCompensator(shuntId);
            if (shunt != null && shunt.getSectionCount() != sectionCount) {
                actions.add(new ShuntCompensatorPositionActionBuilder().withId(shuntId + "_" + sectionCount).withShuntCompensatorId(shuntId)
                    .withSectionCount(sectionCount).build());
            }
        });
        Set<String> hvdcLineIds = new TreeSet<>(delta.getHvdcAcEmulation().keySet());
        hvdcLineIds.addAll(delta.getHvdcSetpoints().keySet());
        hvdcLineIds.forEach(hvdcLineId -> addHvdcAction(hvdcLineId, actions));
        return actions;
    }

    private void addHvdcAction(String hvdcLineId, List<Action> actions) {
        HvdcLine hvdcLine = baseNetwork.getHvdcLine(hvdcLineId);
        if (hvdcLine == null) {
            return;
        }
        boolean inAcEmulationInBaseNetwork = isInAcEmulation(baseNetwork, hvdcLineId);
        boolean inAcEmulation = isInAcEmulation(hvdcLineId);
        Double signedSetpoint = delta.getHvdcSetpoint(hvdcLineId);
        if (inAcEmulationInBaseNetwork && !inAcEmulation) {
            // On a network, a line whose AC emulation is deactivated is operated at its active power set-point. A
            // computation simulating the deactivation would instead keep the active power the line had in AC
            // emulation: the set-point of the line is given explicitly.
            actions.add(new HvdcActionBuilder()
                .withId(hvdcLineId + "_ac_emulation_off" + (signedSetpoint != null ? "_" + signedSetpoint : ""))
                .withHvdcId(hvdcLineId)
                .withAcEmulationEnabled(false)
                .withActivePowerSetpoint(signedSetpoint != null ? Math.abs(signedSetpoint) : hvdcLine.getActivePowerSetpoint())
                .withConverterMode(signedSetpoint != null ? getConvertersModeOnceAcEmulationIsDeactivated(signedSetpoint) : hvdcLine.getConvertersMode())
                .withRelativeValue(false)
                .build());
        } else if (!inAcEmulationInBaseNetwork && inAcEmulation) {
            actions.add(new HvdcActionBuilder().withId(hvdcLineId + "_ac_emulation_on").withHvdcId(hvdcLineId).withAcEmulationEnabled(true).build());
        } else if (!inAcEmulation && signedSetpoint != null && Math.abs(signedSetpoint - getSignedSetpoint(hvdcLine)) > EPSILON) {
            // same action as the one of a HVDC range action; on a line operated in AC emulation a set-point changes nothing
            actions.add(new HvdcActionBuilder()
                .withId(hvdcLineId + "_" + signedSetpoint)
                .withHvdcId(hvdcLineId)
                .withActivePowerSetpoint(Math.abs(signedSetpoint))
                .withConverterMode(signedSetpoint < 0 ? HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER : HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER)
                .build());
        }
    }

    private static HvdcLine.ConvertersMode getConvertersModeOnceAcEmulationIsDeactivated(double signedSetpoint) {
        return signedSetpoint > 0 ? HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER : HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER;
    }

    private static double getSignedSetpoint(HvdcLine hvdcLine) {
        return hvdcLine.getConvertersMode() == HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER ? hvdcLine.getActivePowerSetpoint() : -hvdcLine.getActivePowerSetpoint();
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
     * Set-points of the given range actions, as {@code RangeAction::getCurrentSetpoint} would read them in a network
     */
    public RangeActionSetpointResult getSetpoints(Set<RangeAction<?>> rangeActions) {
        Map<RangeAction<?>, Double> setpoints = new HashMap<>();
        rangeActions.forEach(rangeAction -> setpoints.put(rangeAction, getSetpoint(rangeAction)));
        return new RangeActionSetpointResultImpl(setpoints);
    }

    /**
     * Set-point of a range action, as {@code RangeAction::getCurrentSetpoint} would read it in a network. A range
     * action which does not act on a network element has the set-point it has on the base network.
     */
    public double getSetpoint(RangeAction<?> rangeAction) {
        if (rangeAction instanceof PstRangeAction pstRangeAction && getPhaseTapChanger(pstRangeAction.getNetworkElementId()) != null) {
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
        } else if (rangeAction instanceof HvdcRangeAction hvdcRangeAction && delta.getHvdcSetpoint(hvdcRangeAction.getNetworkElementId()) != null) {
            return delta.getHvdcSetpoint(hvdcRangeAction.getNetworkElementId());
        }
        return rangeAction.getCurrentSetpoint(baseNetwork);
    }

    /**
     * Whether the HVDC line of the range action is operated in AC emulation (in which case its set-point cannot be
     * optimized)
     */
    public boolean isInAcEmulation(HvdcRangeAction hvdcRangeAction) {
        return isInAcEmulation(hvdcRangeAction.getNetworkElementId());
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
        return enabled != null ? enabled : isInAcEmulation(baseNetwork, hvdcLineId);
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
        HvdcLinesState baseHvdcLinesState = HvdcLinesState.fromNetwork(baseNetwork);
        Set<String> linesInAcEmulation = new HashSet<>(baseHvdcLinesState.linesInAcEmulation());
        delta.getHvdcAcEmulation().forEach((hvdcLineId, enabled) -> {
            if (Boolean.TRUE.equals(enabled)) {
                linesInAcEmulation.add(hvdcLineId);
            } else {
                linesInAcEmulation.remove(hvdcLineId);
            }
        });
        return new HvdcLinesState(linesInAcEmulation, baseHvdcLinesState.linesWithInvertedConverters(), delta.getHvdcSetpoints());
    }
}
