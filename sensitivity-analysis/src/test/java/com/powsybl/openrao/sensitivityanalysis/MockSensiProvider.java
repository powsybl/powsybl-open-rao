/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.google.auto.service.AutoService;
import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.ContingencyContext;
import com.powsybl.contingency.ContingencyContextType;
import com.powsybl.contingency.strategy.OperatorStrategy;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.sensitivity.SensitivityAnalysisProvider;
import com.powsybl.sensitivity.SensitivityAnalysisResult;
import com.powsybl.sensitivity.SensitivityAnalysisRunParameters;
import com.powsybl.sensitivity.SensitivityFactorReader;
import com.powsybl.sensitivity.SensitivityFunctionType;
import com.powsybl.sensitivity.SensitivityOperatorStrategiesCalculationMode;
import com.powsybl.sensitivity.SensitivityResultWriter;
import com.powsybl.sensitivity.SensitivityVariableType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * @author Sebastien Murgey {@literal <sebastien.murgey at rte-france.com>}
 */
@AutoService(SensitivityAnalysisProvider.class)
public final class MockSensiProvider implements SensitivityAnalysisProvider {

    @Override
    public CompletableFuture<Void> run(Network network,
                                       String s,
                                       SensitivityFactorReader sensitivityFactorReader,
                                       SensitivityResultWriter sensitivityResultWriter,
                                       SensitivityAnalysisRunParameters sensitivityAnalysisRunParameters) {
        return CompletableFuture.runAsync(() -> writeResults(network, sensitivityFactorReader, sensitivityResultWriter, sensitivityAnalysisRunParameters),
            sensitivityAnalysisRunParameters.getComputationManager().getExecutor());
    }

    private void writeResults(Network network,
                              SensitivityFactorReader sensitivityFactorReader,
                              SensitivityResultWriter sensitivityResultWriter,
                              SensitivityAnalysisRunParameters sensitivityAnalysisRunParameters) {
        if (network.getNameOrId().equals("Mock_Exception")) {
            throw new OpenRaoException("Mocked exception");
        }
        // the base case and the contingencies give the "standard" results, or the "alternative" ones if the PST is not
        // at its neutral tap; an operator strategy always gives the "alternative" ones
        TwoWindingsTransformer pst = network.getTwoWindingsTransformer("BBE2AA1  BBE3AA1  1");
        boolean neutralTap = pst == null || pst.getPhaseTapChanger().getTapPosition() == 0;
        List<Contingency> contingencies = sensitivityAnalysisRunParameters.getContingencies();
        List<OperatorStrategy> operatorStrategies = sensitivityAnalysisRunParameters.getOperatorStrategies();
        boolean onlyOperatorStrategies = sensitivityAnalysisRunParameters.getSensitivityAnalysisParameters().getOperatorStrategiesCalculationMode()
            == SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES;

        AtomicReference<Integer> factorIndex = new AtomicReference<>(0);
        sensitivityFactorReader.read((functionType, functionId, variableType, variableId, variableSet, contingencyContext) -> {
            if (contingencyContext.getContextType() == ContingencyContextType.NONE || contingencyContext.getContextType() == ContingencyContextType.ALL) {
                if (neutralTap) {
                    handleNoneAndAllContingencyContextsAtNeutralTap(sensitivityResultWriter, functionType, variableType, factorIndex);
                } else {
                    handleNoneAndAllContingencyContextNotAtNeutralTap(sensitivityResultWriter, functionType, variableType, factorIndex);
                }
            }
            factorIndex.set(factorIndex.get() + 1);
        });

        for (int contingencyIndex = 0; contingencyIndex < contingencies.size(); contingencyIndex++) {
            int finalContingencyIndex = contingencyIndex;
            String contingencyId = contingencies.get(contingencyIndex).getId();
            List<Integer> operatorStrategyIndexes = new ArrayList<>();
            if (!onlyOperatorStrategies) {
                operatorStrategyIndexes.add(-1);
            }
            for (int i = 0; i < operatorStrategies.size(); i++) {
                ContingencyContext context = operatorStrategies.get(i).getContingencyContext();
                if (context.getContextType() == ContingencyContextType.ALL
                    || context.getContextType() == ContingencyContextType.SPECIFIC && contingencyId.equals(context.getContingencyId())) {
                    operatorStrategyIndexes.add(i);
                }
            }
            for (int operatorStrategyIndex : operatorStrategyIndexes) {
                AtomicReference<Integer> factorIndexContingency = new AtomicReference<>(0);
                sensitivityFactorReader.read((functionType, functionId, variableType, variableId, variableSet, contingencyContext) -> {
                    if (contingencyContext.getContextType() == ContingencyContextType.SPECIFIC && contingencyContext.getContingencyId().equals(contingencyId)) {
                        if (operatorStrategyIndex == -1 && neutralTap) {
                            handleSpecificConditionContextAtNeutralTap(sensitivityResultWriter, contingencies, network, functionType, variableType,
                                factorIndexContingency, finalContingencyIndex, operatorStrategyIndex);
                        } else {
                            handleSpecificContingencyContextNotAtNeutralTap(sensitivityResultWriter, functionType, variableType, factorIndexContingency,
                                finalContingencyIndex, operatorStrategyIndex);
                        }
                    }
                    factorIndexContingency.set(factorIndexContingency.get() + 1);
                });
            }
        }
    }

    private static void handleSpecificConditionContextAtNeutralTap(SensitivityResultWriter sensitivityResultWriter,
                                  List<Contingency> contingencies,
                                  Network network,
                                  SensitivityFunctionType functionType,
                                  SensitivityVariableType variableType,
                                  AtomicReference<Integer> factorIndexContingency,
                                  int finalContingencyIndex,
                                  int operatorStrategyIndex) {
        if (variableType == SensitivityVariableType.TRANSFORMER_PHASE) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, -5, -20);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, -5.5, -25);
                    break;
                case BRANCH_CURRENT_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 5, 200);
                    break;
                case BRANCH_CURRENT_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 5.5, 205);
                    break;
                default:
                    throw new AssertionError();
            }
        } else if (variableType == SensitivityVariableType.INJECTION_ACTIVE_POWER) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 6, -20);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 6.5, -25);
                    break;
                case BRANCH_CURRENT_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 12, 40);
                    break;
                case BRANCH_CURRENT_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 17, 45);
                    break;
                default:
                    throw new AssertionError();
            }
        } else if (variableType == SensitivityVariableType.HVDC_LINE_ACTIVE_POWER) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 7, -25);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 7.5, -26);
                    break;
                case BRANCH_CURRENT_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 8, -30);
                    break;
                case BRANCH_CURRENT_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 8.5, -31);
                    break;
                default:
                    throw new AssertionError();
            }
        } else {
            throw new AssertionError();
        }
        if (contingencies.get(finalContingencyIndex).getElements().stream().anyMatch(e -> network.getIdentifiable(e.getId()) == null)) {
            sensitivityResultWriter.writeStateStatus(finalContingencyIndex, operatorStrategyIndex, SensitivityAnalysisResult.Status.FAILURE);
        } else {
            sensitivityResultWriter.writeStateStatus(finalContingencyIndex, operatorStrategyIndex, SensitivityAnalysisResult.Status.SUCCESS);
        }
    }

    private static void handleNoneAndAllContingencyContextsAtNeutralTap(SensitivityResultWriter sensitivityResultWriter,
                                  SensitivityFunctionType functionType,
                                  SensitivityVariableType variableType,
                                  AtomicReference<Integer> factorIndex) {
        if (variableType == SensitivityVariableType.TRANSFORMER_PHASE) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.5, 10);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.55, 15);
                    break;
                case BRANCH_CURRENT_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.25, 25);
                    break;
                case BRANCH_CURRENT_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.30, 30);
                    break;
                default:
                    throw new AssertionError();
            }
        } else if (variableType == SensitivityVariableType.INJECTION_ACTIVE_POWER) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.14, 10);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.19, 15);
                    break;
                case BRANCH_CURRENT_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.28, 20);
                    break;
                case BRANCH_CURRENT_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.33, 25);
                    break;
                default:
                    throw new AssertionError();
            }
        } else if (variableType == SensitivityVariableType.HVDC_LINE_ACTIVE_POWER) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.34, 30);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.35, 35);
                    break;
                case BRANCH_CURRENT_1:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.44, 40);
                    break;
                case BRANCH_CURRENT_2:
                    sensitivityResultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 0.49, 45);
                    break;
                default:
                    throw new AssertionError();
            }
        } else {
            throw new AssertionError();
        }
    }

    private static void handleSpecificContingencyContextNotAtNeutralTap(SensitivityResultWriter resultWriter,
                                  SensitivityFunctionType functionType,
                                  SensitivityVariableType variableType,
                                  AtomicReference<Integer> factorIndexContingency,
                                  int finalContingencyIndex,
                                  int operatorStrategyIndex) {
        if (variableType == SensitivityVariableType.TRANSFORMER_PHASE) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, -2.5, -40);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, -3.0, -45);
                    break;
                case BRANCH_CURRENT_1:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 9, 90);
                    break;
                case BRANCH_CURRENT_2:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 9.5, 95);
                    break;
                default:
                    throw new AssertionError();
            }
        } else if (variableType == SensitivityVariableType.INJECTION_ACTIVE_POWER) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 6.6, -40);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 7.1, -45);
                    break;
                case BRANCH_CURRENT_1:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 12.6, -80);
                    break;
                case BRANCH_CURRENT_2:
                    resultWriter.writeSensitivityValue(factorIndexContingency.get(), finalContingencyIndex, operatorStrategyIndex, 13.1, -85);
                    break;
                default:
                    throw new AssertionError();
            }
        }
        resultWriter.writeStateStatus(finalContingencyIndex, operatorStrategyIndex, SensitivityAnalysisResult.Status.SUCCESS);
    }

    private static void handleNoneAndAllContingencyContextNotAtNeutralTap(SensitivityResultWriter resultWriter,
                                  SensitivityFunctionType functionType,
                                  SensitivityVariableType variableType,
                                  AtomicReference<Integer> factorIndex) {
        if (variableType == SensitivityVariableType.TRANSFORMER_PHASE) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 1.5, 110);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 2.0, 115);
                    break;
                case BRANCH_CURRENT_1:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 1.25, 1100);
                    break;
                case BRANCH_CURRENT_2:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 1.30, 1105);
                    break;
                default:
                    throw new AssertionError();
            }
        } else if (variableType == SensitivityVariableType.INJECTION_ACTIVE_POWER) {
            switch (functionType) {
                case BRANCH_ACTIVE_POWER_1:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 1.14, 110);
                    break;
                case BRANCH_ACTIVE_POWER_2:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 1.19, 115);
                    break;
                case BRANCH_CURRENT_1:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 2.14, 210);
                    break;
                case BRANCH_CURRENT_2:
                    resultWriter.writeSensitivityValue(factorIndex.get(), -1, -1, 2.19, 215);
                    break;
                default:
                    throw new AssertionError();
            }
        } else {
            throw new AssertionError();
        }
    }

    @Override
    public String getName() {
        return "MockSensi";
    }

    @Override
    public String getVersion() {
        return "1.0";
    }
}
