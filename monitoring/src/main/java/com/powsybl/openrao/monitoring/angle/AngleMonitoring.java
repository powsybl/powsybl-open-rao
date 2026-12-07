/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.monitoring.angle;

import com.powsybl.action.Action;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.LoadAction;
import com.powsybl.computation.ComputationManager;
import com.powsybl.glsk.commons.CountryEICode;
import com.powsybl.glsk.commons.ZonalData;
import com.powsybl.iidm.modification.scalable.Scalable;
import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Injection;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Substation;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.AngleCnec;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.monitoring.AbstractMonitoring;
import com.powsybl.openrao.monitoring.MonitoringInput;
import com.powsybl.openrao.monitoring.MonitoringSecurityAnalysis;
import com.powsybl.openrao.monitoring.redispatching.RedispatchAction;
import com.powsybl.openrao.monitoring.results.MonitoringResult;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_LOGS;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;
import static com.powsybl.openrao.monitoring.Monitoring.postProcessAngleMonitoringResult;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 * @author Mohamed Ben Rejeb {@literal <mohamed.ben-rejeb at rte-france.com>}
 */
public class AngleMonitoring extends AbstractMonitoring<AngleCnec> {

    public AngleMonitoring(String loadFlowProvider, LoadFlowParameters loadFlowParameters) {
        super(loadFlowProvider, loadFlowParameters);
    }

    public AngleMonitoring(String loadFlowProvider, LoadFlowParameters loadFlowParameters, ComputationManager computationManager) {
        super(loadFlowProvider, loadFlowParameters, computationManager);
    }

    /**
     * Main function : runs AngleMonitoring computation on all AngleCnecs defined in the CRAC.
     * Returns an RaoResult enhanced with AngleMonitoringResult
     */
    public static RaoResult runAndUpdateRaoResult(String loadFlowProvider,
                                                  RaoParameters raoParameters,
                                                  int numberOfLoadFlowsInParallel,
                                                  MonitoringInput monitoringInput) throws OpenRaoException {
        checkPhysicalParameter(monitoringInput, PhysicalParameter.ANGLE);
        final MonitoringResult angleMonitoringResult = new AngleMonitoring(
            loadFlowProvider,
            LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters()
        ).runMonitoring(monitoringInput, numberOfLoadFlowsInParallel);
        return postProcessAngleMonitoringResult(angleMonitoringResult, monitoringInput, raoParameters);
    }

    /**
     * The computation manager can be used by the caller to execute actions before and/or after running the loadflow.
     * In particular, GridCapa relies on it to inject task-id in the MDC in order to bind logs with tasks.
     */
    public static RaoResult runAndUpdateRaoResult(String loadFlowProvider,
                                                  RaoParameters raoParameters,
                                                  ComputationManager computationManager,
                                                  int numberOfLoadFlowsInParallel,
                                                  MonitoringInput monitoringInput) throws OpenRaoException {
        checkPhysicalParameter(monitoringInput, PhysicalParameter.ANGLE);
        final MonitoringResult angleMonitoringResult = new AngleMonitoring(
            loadFlowProvider,
            LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters(),
            computationManager
        ).runMonitoring(monitoringInput, numberOfLoadFlowsInParallel);
        return postProcessAngleMonitoringResult(angleMonitoringResult, monitoringInput, raoParameters);
    }

    @Override
    // For angle monitoring, we only keep network actions that only have elementary actions that are injection action
    protected Set<NetworkAction> getValidNetworkActionsAssociatedToCnec(Network network, Crac crac, Cnec cnec, PhysicalParameter physicalParameter, ZonalData<Scalable> scalableZonalData) {
        Set<NetworkAction> availableNetworkActions =
            crac.getNetworkActions().stream()
                .filter(networkAction ->
                    networkAction.getUsageRules().stream()
                        .filter(OnConstraint.class::isInstance)
                        .map(OnConstraint.class::cast)
                        .anyMatch(onConstraint -> onConstraint.getCnec().equals(cnec)))
                .filter(networkAction -> networkAction.getElementaryActions().stream()
                    .allMatch(ea -> isValidInjectionAction(ea, network, networkAction.getId())))
                .collect(Collectors.toSet());

        if (!availableNetworkActions.isEmpty()) {
            Set<Country> glskCountries = getCountriesFromGlsk(scalableZonalData);
            Map<Injection<?>, Double> setpointPerNetworkElement = new HashMap<>();
            availableNetworkActions = availableNetworkActions.stream().filter(networkAction -> networkAction.getElementaryActions().stream()
                .allMatch(ea ->
                    checkWithGlsk(glskCountries, getCountryFromInjectionAction(ea, network), networkAction.getId()) &&
                        checkNetworkActionsCoherence(ea, network, setpointPerNetworkElement)
                )).collect(Collectors.toSet());
        }

        return availableNetworkActions;
    }

    @Override
    protected List<Action> simulateNetworkActions(Network network, List<Action> simulatedActions, Set<NetworkAction> networkActionsToApply, ZonalData<Scalable> scalableZonalData, State state) {
        // Active power of the injections which is not the one of the network: the one given by the actions already simulated
        Map<String, Double> simulatedActivePowers = new HashMap<>();
        simulatedActions.forEach(action -> {
            if (action instanceof GeneratorAction generatorAction && generatorAction.getActivePowerValue().isPresent() && !generatorAction.isActivePowerRelativeValue().orElse(false)) {
                simulatedActivePowers.put(generatorAction.getGeneratorId(), generatorAction.getActivePowerValue().getAsDouble());
            } else if (action instanceof LoadAction loadAction && loadAction.getActivePowerValue().isPresent() && !loadAction.isRelativeValue()) {
                simulatedActivePowers.put(loadAction.getLoadId(), loadAction.getActivePowerValue().getAsDouble());
            }
        });

        // Make sure that the network will be balanced if injection actions are going to be applied -> for the load flow to converge.
        // Ex. if we have to decrease the power of a generator, we need to re-balance the network by increasing the power elsewhere in the country.
        // This needs the setpoint of the injection elements BEFORE the network actions
        List<Action> actions = new ArrayList<>(computeRebalancingActions(network, simulatedActivePowers, networkActionsToApply, scalableZonalData));

        // Simulate all the actions
        networkActionsToApply.stream().sorted(Comparator.comparing(NetworkAction::getId)).forEach(networkAction -> {
            BUSINESS_LOGS.info("Applying network action {} on state {}.", networkAction.getId(), state);
            actions.addAll(networkAction.getElementaryActions());
        });
        return actions;
    }

    @Override
    protected AngleCnecMonitoringResult computeCnecResult(AngleCnec angleCnec, Network network, MonitoringSecurityAnalysis.NetworkValues values, Unit unit) {
        return new AngleCnecMonitoringResult(angleCnec, unit, network, values::angles);
    }

    @Override
    protected Set<String> getVoltageLevelIds(AngleCnec angleCnec, Network network) {
        Set<String> voltageLevelIds = new HashSet<>();
        for (String elementId : List.of(angleCnec.getExportingNetworkElementId(), angleCnec.getImportingNetworkElementId())) {
            if (network.getBusBreakerView().getBus(elementId) != null) {
                voltageLevelIds.add(network.getBusBreakerView().getBus(elementId).getVoltageLevel().getId());
            } else if (network.getVoltageLevel(elementId) != null) {
                voltageLevelIds.add(elementId);
            }
        }
        return voltageLevelIds;
    }

    @Override
    protected Set<AngleCnec> getCnecs(Crac crac) {
        return crac.getAngleCnecs();
    }

    @Override
    protected AngleCnecMonitoringResult makeFailedCnecResult(AngleCnec cnec) {
        return new AngleCnecMonitoringResult(cnec, Unit.DEGREE, Double.NaN);
    }

    // Helper functions

    /**
     * The actions rebalancing the countries of the injections the network actions change. The network is not modified.
     *
     * @param simulatedActivePowers active power of the injections whose value is not the one of the network, by
     *                              injection id
     */
    protected List<Action> computeRebalancingActions(Network network, Map<String, Double> simulatedActivePowers, Set<NetworkAction> networkActionsToApply, ZonalData<Scalable> scalableZonalData) {
        // Get setpoint per network element
        Map<Injection<?>, Double> setpointPerNetworkElement = new HashMap<>();
        networkActionsToApply.forEach(networkAction -> networkAction.getElementaryActions().forEach(ea ->
            setpointPerNetworkElement.put(getInjectionSetpointIdentifiable(ea, network), getSetPointValue(ea))
        ));

        // Get power to be redispatched and network elements to be excluded
        List<Action> rebalancingActions = new ArrayList<>();
        // a redispatching starts from the active powers the previous ones give
        Map<String, Double> activePowers = new HashMap<>(simulatedActivePowers);
        EnumMap<Country, Double> powerToBeRedispatchedPerCountry = new EnumMap<>(Country.class);
        Set<String> networkElementsToBeExcluded = setpointPerNetworkElement.keySet().stream().map(Injection::getId).collect(Collectors.toSet());
        setpointPerNetworkElement.forEach((injectionElement, setPoint) -> {
            Country country = injectionElement.getTerminal().getVoltageLevel().getSubstation().get().getCountry().get();
            powerToBeRedispatchedPerCountry.merge(country, getPowerToRedispatch(injectionElement, setPoint, simulatedActivePowers), Double::sum);
        });

        // Apply "redispatch" actions per country
        powerToBeRedispatchedPerCountry.forEach((country, powerToRedispatch) -> {
            BUSINESS_LOGS.info("Redispatching {} MW in {} [start]", powerToRedispatch, country);
            // Necessarily exist because we check beforehand if the country is in the GLSK
            List<Scalable> countryScalables = scalableZonalData.getDataPerZone().entrySet().stream().filter(entry -> country.equals(new CountryEICode(entry.getKey()).getCountry()))
                .map(Map.Entry::getValue).toList();
            if (countryScalables.size() > 1) {
                throw new OpenRaoException(String.format("> 1 (%s) glskPoints defined for country %s", countryScalables.size(), country));
            }
            List<Action> countryActions = new RedispatchAction(powerToRedispatch, networkElementsToBeExcluded, countryScalables.get(0)).toActions(network, activePowers);
            countryActions.forEach(action -> {
                if (action instanceof GeneratorAction generatorAction) {
                    activePowers.put(generatorAction.getGeneratorId(), generatorAction.getActivePowerValue().getAsDouble());
                } else if (action instanceof LoadAction loadAction) {
                    activePowers.put(loadAction.getLoadId(), loadAction.getActivePowerValue().getAsDouble());
                }
            });
            rebalancingActions.addAll(countryActions);
            BUSINESS_LOGS.info("Redispatching {} MW in {} [end]", powerToRedispatch, country);
        });
        return rebalancingActions;
    }

    private boolean isValidInjectionAction(Action ea,
                                           Network network,
                                           String naId) {

        if (!(ea instanceof LoadAction) && !(ea instanceof GeneratorAction)) {
            BUSINESS_WARNS.warn("Remedial action {} is ignored : it has an elementary action that's not an injection setpoint.", naId);
            return false;
        }

        Injection<?> ne = getInjectionSetpointIdentifiable(ea, network);
        if (ne == null) {
            BUSINESS_WARNS.warn("Remedial action {} is ignored : its elementary action targets a network element that is missing in the network.", naId);
            return false;
        }

        Optional<Substation> substation = ne.getTerminal().getVoltageLevel().getSubstation();

        if (substation.isEmpty()) {
            BUSINESS_WARNS.warn("Remedial action {} is ignored : it has an elementary action that doesn't have a substation.", naId);
            return false;
        }

        Optional<Country> country = substation.get().getCountry();
        if (country.isEmpty()) {
            BUSINESS_WARNS.warn("Remedial action {} is ignored : it has an elementary action that doesn't have a country.", naId);
            return false;
        }

        return true;
    }

    private boolean checkWithGlsk(Set<Country> glskCountries, Country country, String naId) {
        if (!glskCountries.contains(country)) {
            BUSINESS_WARNS.warn("Remedial action {} is ignored : it has an elementary action on a country that's not defined in the GLSK.", naId);
            return false;
        }
        return true;
    }

    /**
     * Check if the setpoint of the given elementary action is coherent with the setpoints of the other elementary actions targeting the same network element.
     */
    private boolean checkNetworkActionsCoherence(Action ea, Network network, Map<Injection<?>, Double> setpointPerNetworkElement) {
        Injection<?> ne = getInjectionSetpointIdentifiable(ea, network);
        String networkElementId = ne.getId();
        double setPoint = getSetPointValue(ea);
        Double previousSetPoint = setpointPerNetworkElement.putIfAbsent(ne, setPoint);
        if (previousSetPoint != null && Double.compare(previousSetPoint, setPoint) != 0) {
            String errorMsg = String.format("Two elementary actions target the same element '%s' with different setpoints: %s and %s", networkElementId, previousSetPoint, setPoint);
            BUSINESS_LOGS.error(errorMsg);
            throw new OpenRaoException(errorMsg);
        }
        return true;
    }

    private Injection<?> getInjectionSetpointIdentifiable(Action ea, Network network) {
        if (ea instanceof GeneratorAction generatorAction) {
            return (Injection<?>) network.getIdentifiable(generatorAction.getGeneratorId());
        }
        if (ea instanceof LoadAction loadAction) {
            return (Injection<?>) network.getIdentifiable(loadAction.getLoadId());
        } else {
            throw new OpenRaoException(String.format("Elementary action %s is not a generator or load action", ea.getId()));
        }
    }

    private double getPowerToRedispatch(Injection<?> ne, Double setpoint, Map<String, Double> simulatedActivePowers) {
        return switch (ne.getType()) {
            case GENERATOR -> simulatedActivePowers.getOrDefault(ne.getId(), ((Generator) ne).getTargetP()) - setpoint;
            case LOAD -> -simulatedActivePowers.getOrDefault(ne.getId(), ((Load) ne).getP0()) + setpoint;
            default -> throw new OpenRaoException(String.format(
                "Network element %s of type %s is not a generator or load", ne.getId(), ne.getType()
            ));
        };
    }

    private double getSetPointValue(Action ea) {
        if (ea instanceof GeneratorAction generatorAction) {
            return generatorAction.getActivePowerValue().getAsDouble();
        }
        if (ea instanceof LoadAction loadAction) {
            return loadAction.getActivePowerValue().getAsDouble();
        }
        throw new OpenRaoException(String.format("Elementary action %s is not a generator or load action", ea.getId()));
    }

    private Country getCountryFromInjectionAction(Action ea, Network network) {
        Injection<?> ne = getInjectionSetpointIdentifiable(ea, network);
        return ne.getTerminal().getVoltageLevel().getSubstation().get().getCountry().get();
    }

    private static Set<Country> getCountriesFromGlsk(ZonalData<Scalable> scalableZonalData) {
        Set<Country> glskCountries = new TreeSet<>(Comparator.comparing(Country::getName));
        if (Objects.isNull(scalableZonalData)) {
            String error = "ScalableZonalData undefined (no GLSK given)";
            BUSINESS_LOGS.error(error);
            throw new OpenRaoException(error);
        }
        for (String zone : scalableZonalData.getDataPerZone().keySet()) {
            glskCountries.add(new CountryEICode(zone).getCountry());
        }
        return glskCountries;
    }

}
