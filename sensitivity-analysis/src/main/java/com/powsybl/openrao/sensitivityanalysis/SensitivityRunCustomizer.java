/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.iidm.network.Network;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * What is specific to a sensitivity provider in the way its analyses are run. The implementations are found with a
 * {@link ServiceLoader}: this module does not know any sensitivity provider.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public interface SensitivityRunCustomizer {

    /**
     * What a customizer holds during one analysis
     */
    interface Run extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * True if the provider, with these parameters, takes advantage of the same actions being declared to every
     * analysis (see {@link ActionPool}).
     */
    boolean usesActionPool(String sensitivityProvider, SensitivityAnalysisParameters parameters);

    /**
     * Called before each analysis, which may be run at the same time as other ones on the same network.
     *
     * @param parameters the parameters of this analysis only: they may be modified
     * @return closed once the analysis is over
     */
    Run prepare(Network network, String sensitivityProvider, SensitivityAnalysisParameters parameters);

    /**
     * All the customizers found, as a single one
     */
    static SensitivityRunCustomizer findAll() {
        return Holder.ALL;
    }

    final class Holder {
        private static final SensitivityRunCustomizer ALL = load();

        private Holder() {
        }

        private static SensitivityRunCustomizer load() {
            List<SensitivityRunCustomizer> customizers = new ArrayList<>();
            ServiceLoader.load(SensitivityRunCustomizer.class).forEach(customizers::add);
            return new SensitivityRunCustomizer() {
                @Override
                public boolean usesActionPool(String sensitivityProvider, SensitivityAnalysisParameters parameters) {
                    return customizers.stream().anyMatch(customizer -> customizer.usesActionPool(sensitivityProvider, parameters));
                }

                @Override
                public Run prepare(Network network, String sensitivityProvider, SensitivityAnalysisParameters parameters) {
                    List<Run> runs = new ArrayList<>();
                    boolean prepared = false;
                    try {
                        for (SensitivityRunCustomizer customizer : customizers) {
                            runs.add(customizer.prepare(network, sensitivityProvider, parameters));
                        }
                        prepared = true;
                    } finally {
                        if (!prepared) {
                            runs.forEach(Run::close);
                        }
                    }
                    return () -> runs.forEach(Run::close);
                }
            };
        }
    }
}
