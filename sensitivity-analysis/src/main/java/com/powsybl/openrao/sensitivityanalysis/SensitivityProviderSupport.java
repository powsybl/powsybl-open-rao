/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;

import java.util.ServiceLoader;

/**
 * Everything which is specific to a computation provider: the actions it can simulate instead of having them applied
 * on the network, and the way its sensitivity analyses are run. The implementations are found with a
 * {@link ServiceLoader}: this module does not know any provider.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public interface SensitivityProviderSupport {

    /**
     * What is held during one analysis
     */
    interface Run extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Name of the provider this support is for
     */
    String getProviderName();

    /**
     * Whether the provider can simulate this kind of action (in the operator strategies of an analysis), whatever
     * the network element it operates.
     */
    boolean canSimulate(Action action, LoadFlowParameters parameters);

    /**
     * True if the provider, with these parameters, takes advantage of the same actions being declared to every
     * analysis (see {@link ActionPool}).
     */
    default boolean usesActionPool(SensitivityAnalysisParameters parameters) {
        return false;
    }

    /**
     * Called before each sensitivity analysis, which may be run at the same time as other ones on the same network.
     *
     * @param parameters the parameters of this analysis only: they may be modified
     * @return closed once the analysis is over
     */
    default Run prepare(Network network, SensitivityAnalysisParameters parameters) {
        return () -> { };
    }

    /**
     * The support of a provider. A provider without support cannot simulate any action.
     */
    static SensitivityProviderSupport find(String providerName) {
        for (SensitivityProviderSupport support : Holder.SUPPORTS) {
            if (support.getProviderName().equals(providerName)) {
                return support;
            }
        }
        return new SensitivityProviderSupport() {
            @Override
            public String getProviderName() {
                return providerName;
            }

            @Override
            public boolean canSimulate(Action action, LoadFlowParameters parameters) {
                return false;
            }
        };
    }

    final class Holder {
        private static final Iterable<SensitivityProviderSupport> SUPPORTS = ServiceLoader.load(SensitivityProviderSupport.class).stream()
            .map(ServiceLoader.Provider::get)
            .toList();

        private Holder() {
        }
    }
}
