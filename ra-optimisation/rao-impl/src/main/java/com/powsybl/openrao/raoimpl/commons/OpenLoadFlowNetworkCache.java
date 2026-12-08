/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.google.auto.service.AutoService;
import com.powsybl.iidm.network.Network;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import com.powsybl.openrao.sensitivityanalysis.SensitivityRunCustomizer;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;

import java.util.BitSet;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Use of the network cache of OpenLoadFlow ("fast restart") by the sensitivity analyses of the RAO, when it is enabled
 * in the load flow parameters ({@code networkCacheEnabled}). It only exists for DC sensitivity analyses.
 * <p>
 * OpenLoadFlow keeps one entry per network, variant and scope, which holds a model of the network that an analysis
 * modifies while it runs: analyses run at the same time on the same network must have different scopes. A scope is
 * taken here for the time of an analysis, among as few scopes as possible: an analysis finds the model the previous
 * ones have left.
 * <p>
 * This is the only place where the RAO knows this cache.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
@AutoService(SensitivityRunCustomizer.class)
public class OpenLoadFlowNetworkCache implements SensitivityRunCustomizer {

    private static final String PROVIDER = "OpenLoadFlow";

    private static final String SCOPE_PREFIX = "open-rao-";

    // scopes in use, per network
    private static final Map<Network, BitSet> USED_SCOPES = new WeakHashMap<>();

    private static boolean isCacheUsed(String sensitivityProvider, SensitivityAnalysisParameters parameters) {
        if (!PROVIDER.equals(sensitivityProvider) || !parameters.getLoadFlowParameters().isDc()) {
            return false;
        }
        OpenLoadFlowParameters openLoadFlowParameters = parameters.getLoadFlowParameters().getExtension(OpenLoadFlowParameters.class);
        return openLoadFlowParameters != null && openLoadFlowParameters.isNetworkCacheEnabled();
    }

    @Override
    public boolean usesActionPool(String sensitivityProvider, SensitivityAnalysisParameters parameters) {
        // the cached model is rebuilt each time the elements the declared actions may operate change
        return isCacheUsed(sensitivityProvider, parameters);
    }

    @Override
    public Run prepare(Network network, String sensitivityProvider, SensitivityAnalysisParameters parameters) {
        if (!isCacheUsed(sensitivityProvider, parameters)) {
            return () -> { };
        }
        int scope = acquireScope(network);
        parameters.getLoadFlowParameters().getExtension(OpenLoadFlowParameters.class).setNetworkCacheScope(SCOPE_PREFIX + scope);
        return () -> releaseScope(network, scope);
    }

    private static int acquireScope(Network network) {
        synchronized (USED_SCOPES) {
            BitSet usedScopes = USED_SCOPES.computeIfAbsent(network, n -> new BitSet());
            int scope = usedScopes.nextClearBit(0);
            usedScopes.set(scope);
            return scope;
        }
    }

    private static void releaseScope(Network network, int scope) {
        synchronized (USED_SCOPES) {
            BitSet usedScopes = USED_SCOPES.get(network);
            if (usedScopes != null) {
                usedScopes.clear(scope);
            }
        }
    }
}
