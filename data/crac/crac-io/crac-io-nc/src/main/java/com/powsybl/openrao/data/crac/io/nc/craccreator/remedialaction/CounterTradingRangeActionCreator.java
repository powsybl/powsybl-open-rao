/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.remedialaction;

import com.powsybl.glsk.commons.CountryEICode;
import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Substation;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.networkarea.BorderBasedCountryArea;
import com.powsybl.openrao.commons.TsoEICode;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeActionAdder;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.commons.api.ImportStatus;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmCounterTradeHelper;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracUtils;
import com.powsybl.openrao.data.crac.io.nc.objects.CountertradeRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author Víctor Cardozo {@literal <victor.cardozo at artelys.com>}
 */
public class CounterTradingRangeActionCreator {
    /**
     * The CRAC object being built.
     */
    private final Crac crac;
    /**
     * NC CRAC creation parameters.
     */
    private final NcCracCreationParameters ncCracCreationParameters;
    /**
     * Network used to compute connected areas and net positions (assumed to already carry a load flow result).
     */
    private final Network network;
    /**
     * Country areas used to compute border exchanges, created once per country.
     */
    private final Map<Country, BorderBasedCountryArea> countryAreas = new EnumMap<>(Country.class);

    public CounterTradingRangeActionCreator(Crac crac,
                                            Network network,
                                            NcCracCreationParameters ncCracCreationParameters) {
        this.crac = crac;
        this.ncCracCreationParameters = ncCracCreationParameters;
        this.network = network;
    }

    /**
     * Get the Counter Trading Range Action Adder object to create a CounterTradingRangeActions
     *
     * @param countertradeRemedialAction        Native CountertradeRemedialAction object
     * @param remedialActionId                  ID of the RemedialAction (RA id)
     * @param alterations                       alteration messages
     * @return CounterTradeRangeActionAdder     object with the counter trading range action added (if valid)
     */
    public CounterTradeRangeActionAdder getCounterTradeRangeActionAdder(CountertradeRemedialAction countertradeRemedialAction,
                                                                        String remedialActionId, List<String> alterations) {

        validateCountertradeRemedialAction(countertradeRemedialAction, remedialActionId);

        String area = getAreaId(countertradeRemedialAction, remedialActionId);

        IidmCounterTradeHelper iidmCounterTradeHelper = new IidmCounterTradeHelper(area, network);
        List<String> neighbors = iidmCounterTradeHelper.getNeighbors();

        // The initial net position is NaN if it cannot be computed: the economic limits are then ignored
        double initialNetPosition = computeInitialNetPosition(area, neighbors);
        if (Double.isNaN(initialNetPosition) && hasAnyValue(countertradeRemedialAction.minEconomicP(), countertradeRemedialAction.maxEconomicP())) {
            alterations.add(String.format("CT RA %s: NP of %s unavailable (%s). minEconomicP and maxEconomicP ignored.",
                    remedialActionId, area, getNetPositionUnavailableReason(neighbors)));
        }

        // Both SSI values come from the same origin: the CountertradeRemedialAction if it provides any, the RemedialActionGroup otherwise
        boolean useCountertradeValues = hasAnyValue(countertradeRemedialAction.maxRegulatingUp(), countertradeRemedialAction.maxRegulatingDown());
        double maxRegulatingUp = useCountertradeValues ? countertradeRemedialAction.maxRegulatingUp() : countertradeRemedialAction.groupMaxRegulatingUp();
        double maxRegulatingDown = useCountertradeValues ? countertradeRemedialAction.maxRegulatingDown() : countertradeRemedialAction.groupMaxRegulatingDown();

        // Checks for the min and max range
        double minRange = getMinRange(countertradeRemedialAction, remedialActionId, area, initialNetPosition, maxRegulatingDown, alterations);
        double maxRange = getMaxRange(countertradeRemedialAction, remedialActionId, area, initialNetPosition, maxRegulatingUp, alterations);
        if (minRange > maxRange) {
            throw new OpenRaoImportException(ImportStatus.INCONSISTENCY_IN_DATA,
                    String.format("Remedial action %s will not be imported because its range is empty: the min range %s is greater than the max range %s.",
                            remedialActionId, minRange, maxRange));
        }

        CounterTradeRangeActionAdder counterTradeRangeActionAdder = crac.newCounterTradeRangeAction()
                .withId(remedialActionId)
                .withName(countertradeRemedialAction.name())
                .withOperator(NcCracUtils.safeGetOperator(countertradeRemedialAction.operator()))
                .newRange().withMin(minRange).withMax(maxRange).add()
                .withInitialSetpoint(0.)
                .withAreaId(area);

        neighbors.forEach(neighbor -> counterTradeRangeActionAdder.newConnectedArea().withAreaId(neighbor).add());
        return counterTradeRangeActionAdder;
    }

    /**
     * Compute the initial net position of an area as the sum of its border exchanges with each of its neighbors.
     * Neighbors are the areas sharing a border with it in the network.
     *
     * @param area       Country code of the area
     * @param neighbors  Country codes of the areas sharing a border with the area
     * @return the net position, or NaN if it cannot be computed (no neighbor in the network, or no load flow result on a border)
     */
    private double computeInitialNetPosition(String area, List<String> neighbors) {
        if (neighbors.isEmpty()) {
            return Double.NaN;
        }
        Country country = Country.valueOf(area);
        Set<Country> neighborCountries = neighbors.stream().map(Country::valueOf).collect(Collectors.toSet());
        if (isBorderFlowMissing(country, neighborCountries)) {
            return Double.NaN;
        }
        return neighbors.stream()
                .mapToDouble(neighbor -> getBorderExchange(country, Country.valueOf(neighbor)))
                .sum();
    }

    /**
     * Reason why the initial net position could not be computed (see computeInitialNetPosition).
     */
    private static String getNetPositionUnavailableReason(List<String> neighbors) {
        return neighbors.isEmpty() ? "no neighbouring area in the network" : "missing flow on a border of the area in the network";
    }

    /**
     * Check whether the flow is missing (NaN) on a connected terminal of a line, tie-line or HVDC line between the country
     * and one of its neighbors. BorderBasedCountryArea silently counts such flows as 0, so they must be detected beforehand.
     */
    private boolean isBorderFlowMissing(Country country, Set<Country> neighbors) {
        return Stream.of(
                network.getLineStream().map(line -> List.of(line.getTerminal1(), line.getTerminal2())),
                network.getTieLineStream().map(tieLine -> List.of(tieLine.getTerminal1(), tieLine.getTerminal2())),
                network.getHvdcLineStream().map(hvdcLine -> List.of(hvdcLine.getConverterStation1().getTerminal(), hvdcLine.getConverterStation2().getTerminal())))
            .flatMap(Function.identity())
            .filter(terminals -> isBorder(terminals.getFirst(), terminals.get(1), country, neighbors))
            .flatMap(List::stream)
            .anyMatch(terminal -> terminal.isConnected() && Double.isNaN(terminal.getP()));
    }

    private static boolean isBorder(Terminal terminal1, Terminal terminal2, Country country, Set<Country> neighbors) {
        Country country1 = getCountry(terminal1);
        Country country2 = getCountry(terminal2);
        return country1 == country && neighbors.contains(country2) || country2 == country && neighbors.contains(country1);
    }

    private static Country getCountry(Terminal terminal) {
        return terminal.getVoltageLevel().getSubstation().flatMap(Substation::getCountry).orElse(null);
    }

    /**
     * Get the flow leaving the country 'from' towards the country 'to'.
     */
    private double getBorderExchange(Country from, Country to) {
        return getCountryArea(from).getLeavingFlowToCountry(getCountryArea(to));
    }

    private BorderBasedCountryArea getCountryArea(Country country) {
        return countryAreas.computeIfAbsent(country, c -> new BorderBasedCountryArea(network, List.of(c)));
    }

    /**
     * Get the maximum range of a CountertradeRemedialAction, relative to the initial net position of its bidding zone.
     * The regulating limit is maxRegulatingUp and the economic limit is maxEconomicP - initialNetPosition.
     * If maxRegulatingUp is provided -> use it (a message is added if it is larger than the economic limit).
     * Else if the economic limit is available -> use it.
     * Else -> use the value from ncCracCreationParameters, or do not import the remedial action if it is not set.
     *
     * @param countertradeRemedialAction        Native CountertradeRemedialAction
     * @param remedialActionId                  ID of the RemedialAction (RA id)
     * @param area                              Area of the remedial action
     * @param initialNetPosition                Initial net position of the bidding zone (NaN if unavailable)
     * @param maxRegulatingUp                   SSI maxRegulatingUp value
     * @param alterations                       List to store alteration messages
     * @return the maximum range value
     */
    private double getMaxRange(CountertradeRemedialAction countertradeRemedialAction, String remedialActionId, String area,
                               double initialNetPosition, double maxRegulatingUp, List<String> alterations) {
        double maxEconomicP = countertradeRemedialAction.maxEconomicP();
        // NaN if maxEconomicP or the initial net position is not available
        double economicMaxRange = maxEconomicP - initialNetPosition;

        if (!Double.isNaN(maxRegulatingUp)) {
            if (!Double.isNaN(economicMaxRange) && maxRegulatingUp > economicMaxRange) {
                alterations.add(String.format("CT RA %s: upper bound = %s MW, from maxRegulatingUp. Exceeds the economic margin of %s (maxEconomicP %s MW - NP %s MW = %s MW).",
                        remedialActionId, maxRegulatingUp, area, maxEconomicP, initialNetPosition, economicMaxRange));
            }
            return maxRegulatingUp;
        }

        if (!Double.isNaN(economicMaxRange)) {
            alterations.add(String.format("CT RA %s: upper bound = %s MW, from maxEconomicP (%s MW) and NP of %s (%s MW). maxRegulatingUp not provided.",
                    remedialActionId, economicMaxRange, maxEconomicP, area, initialNetPosition));
            return economicMaxRange;
        }

        // Fallback to the value from the parameters
        Double parametersMaxRange = ncCracCreationParameters.getCounterTradingMaxRange();
        if (parametersMaxRange == null) {
            throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because its maximum range was not provided.", remedialActionId));
        }
        String reason = Double.isNaN(maxEconomicP)
                ? "maxRegulatingUp and maxEconomicP not provided."
                : String.format("maxRegulatingUp not provided, maxEconomicP unusable (NP of %s unavailable).", area);
        alterations.add(String.format("CT RA %s: upper bound = %s MW, from counter-trading-max-range. %s", remedialActionId, parametersMaxRange, reason));
        return parametersMaxRange;
    }

    /**
     * Get the minimum range of a CountertradeRemedialAction, relative to the initial net position of its bidding zone.
     * The regulating limit is -maxRegulatingDown and the economic limit is minEconomicP - initialNetPosition.
     * If maxRegulatingDown is provided -> use -maxRegulatingDown (a message is added if it is wider than the economic limit).
     * Else if the economic limit is available -> use it.
     * Else -> use the value from ncCracCreationParameters, or do not import the remedial action if it is not set.
     *
     * @param countertradeRemedialAction        Native CountertradeRemedialAction
     * @param remedialActionId                  ID of the RemedialAction (RA id)
     * @param area                              Area of the remedial action
     * @param initialNetPosition                Initial net position of the bidding zone (NaN if unavailable)
     * @param maxRegulatingDown                 SSI maxRegulatingDown value
     * @param alterations                       List to store alteration messages
     * @return the minimum range value
     */
    private double getMinRange(CountertradeRemedialAction countertradeRemedialAction, String remedialActionId, String area,
                               double initialNetPosition, double maxRegulatingDown, List<String> alterations) {
        double minEconomicP = countertradeRemedialAction.minEconomicP();
        double regulatingMinRange = -maxRegulatingDown;
        // NaN if minEconomicP or the initial net position is not available
        double economicMinRange = minEconomicP - initialNetPosition;

        if (!Double.isNaN(regulatingMinRange)) {
            if (!Double.isNaN(economicMinRange) && regulatingMinRange < economicMinRange) {
                alterations.add(String.format("CT RA %s: lower bound = %s MW, from maxRegulatingDown. Exceeds the economic margin of %s (minEconomicP %s MW - NP %s MW = %s MW).",
                        remedialActionId, regulatingMinRange, area, minEconomicP, initialNetPosition, economicMinRange));
            }
            return regulatingMinRange;
        }

        if (!Double.isNaN(economicMinRange)) {
            alterations.add(String.format("CT RA %s: lower bound = %s MW, from minEconomicP (%s MW) and NP of %s (%s MW). maxRegulatingDown not provided.",
                    remedialActionId, economicMinRange, minEconomicP, area, initialNetPosition));
            return economicMinRange;
        }

        // Fallback to the value from the parameters
        Double parametersMinRange = ncCracCreationParameters.getCounterTradingMinRange();
        if (parametersMinRange == null) {
            throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because its minimum range was not provided.", remedialActionId));
        }
        String reason = Double.isNaN(minEconomicP)
                ? "maxRegulatingDown and minEconomicP not provided."
                : String.format("maxRegulatingDown not provided, minEconomicP unusable (NP of %s unavailable).", area);
        alterations.add(String.format("CT RA %s: lower bound = %s MW, from counter-trading-min-range. %s", remedialActionId, parametersMinRange, reason));
        return parametersMinRange;
    }

    /**
     * Get the area of a CountertradeRemedialAction, from its bidding zone.
     *
     * @param countertradeRemedialAction        Native CountertradeRemedialAction
     * @param remedialActionId                  ID of the RemedialAction (RA id)
     * @return the area code of the counter trading remedial action
     */
    private String getAreaId(CountertradeRemedialAction countertradeRemedialAction, String remedialActionId) {
        String biddingZoneEic = NcCracUtils.getEicFromUrl(countertradeRemedialAction.biddingZone());
        if (biddingZoneEic == null) {
            throw new OpenRaoImportException(
                    ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because the bidding zone is invalid.",
                            remedialActionId));
        }

        try {
            return new CountryEICode(biddingZoneEic).getCountry().toString();
        } catch (IllegalArgumentException e) {
            throw new OpenRaoImportException(ImportStatus.INCONSISTENCY_IN_DATA,
                    String.format("Remedial action %s will not be imported because the bidding zone code %s is invalid.", remedialActionId, biddingZoneEic));
        }
    }

    /**
     * Validate a CountertradeRemedialAction before creating the CounterTradeRangeActionAdder
     *
     * @param countertradeRemedialAction    Native CountertradeRemedialAction object to validate
     * @param remedialActionId              ID of the RemedialAction (RA id)
     */
    private void validateCountertradeRemedialAction(CountertradeRemedialAction countertradeRemedialAction,
                                                    String remedialActionId) {

        if (!countertradeRemedialAction.normalAvailable()) {
            throw new OpenRaoImportException(ImportStatus.NOT_FOR_RAO,
                    String.format("Remedial action %s will not be imported because it is not set to be available.", remedialActionId));
        }

        // Check for null conditions
        String operatorUrl = countertradeRemedialAction.operator();
        if (operatorUrl == null) {
            throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because the counter trading remedial action has a null operator code.", remedialActionId));
        }

        String operatorEic = NcCracUtils.getEicFromUrl(operatorUrl);
        if (operatorEic == null) {
            throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because operator %s does not contain a valid EIC code.", remedialActionId, operatorUrl));
        }

        TsoEICode.fromEICode(operatorEic)
                .orElseThrow(() -> new OpenRaoImportException(ImportStatus.NOT_FOR_RAO,
                        String.format("Remedial action %s will not be imported because system operator %s is not supported.",
                                remedialActionId, operatorEic)));

        // The optional RemedialActionSystemOperator should match the creator of the RA profile, which is the one used as operator
        String systemOperatorUrl = countertradeRemedialAction.remedialActionSystemOperator();
        if (systemOperatorUrl != null && !operatorEic.equals(NcCracUtils.getEicFromUrl(systemOperatorUrl))) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn(String.format(
                    "Remedial action %s: the RemedialActionSystemOperator %s does not match the creator %s of the RA profile, the creator will be used as operator.",
                    remedialActionId, systemOperatorUrl, operatorUrl));
        }

        String biddingZoneUrl = countertradeRemedialAction.biddingZone();
        if (biddingZoneUrl == null) {
            throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because the counter trading remedial action has a null bidding zone code.", remedialActionId));
        }

        // SSI values may be provided by the CountertradeRemedialAction or by the RemedialActionGroup, but not with different values
        double maxRegulatingUp = countertradeRemedialAction.maxRegulatingUp();
        double maxRegulatingDown = countertradeRemedialAction.maxRegulatingDown();
        double groupMaxRegulatingUp = countertradeRemedialAction.groupMaxRegulatingUp();
        double groupMaxRegulatingDown = countertradeRemedialAction.groupMaxRegulatingDown();
        if (hasAnyValue(maxRegulatingUp, maxRegulatingDown) && hasAnyValue(groupMaxRegulatingUp, groupMaxRegulatingDown)
                && (Double.compare(maxRegulatingUp, groupMaxRegulatingUp) != 0 || Double.compare(maxRegulatingDown, groupMaxRegulatingDown) != 0)) {
            throw new OpenRaoImportException(ImportStatus.INCONSISTENCY_IN_DATA,
                    String.format("Remedial action %s will not be imported because its maxRegulatingUp/maxRegulatingDown values are inconsistent: "
                            + "they are defined both in the CountertradeRemedialAction (%s/%s) and in the RemedialActionGroup (%s/%s), with different values.",
                            remedialActionId, maxRegulatingUp, maxRegulatingDown, groupMaxRegulatingUp, groupMaxRegulatingDown));
        }
    }

    private static boolean hasAnyValue(double maxRegulatingUp, double maxRegulatingDown) {
        return !Double.isNaN(maxRegulatingUp) || !Double.isNaN(maxRegulatingDown);
    }

}
