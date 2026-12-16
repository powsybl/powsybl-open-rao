/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.google.auto.service.AutoService;
import com.powsybl.action.Action;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.HvdcAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import com.powsybl.openrao.sensitivityanalysis.SensitivityProviderSupport;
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
@AutoService(SensitivityProviderSupport.class)
public class OpenLoadFlowSupport implements SensitivityProviderSupport {

    private static final String PROVIDER = "OpenLoadFlow";

    private static final String SCOPE_PREFIX = "open-rao-";

    // scopes in use, per network
    private static final Map<Network, BitSet> USED_SCOPES = new WeakHashMap<>();

    private static boolean isCacheUsed(SensitivityAnalysisParameters parameters) {
        if (!parameters.getLoadFlowParameters().isDc()) {
            return false;
        }
        OpenLoadFlowParameters openLoadFlowParameters = parameters.getLoadFlowParameters().getExtension(OpenLoadFlowParameters.class);
        return openLoadFlowParameters != null && openLoadFlowParameters.isNetworkCacheEnabled();
    }

    @Override
    public String getProviderName() {
        return PROVIDER;
    }

    /**
     * In AC, OpenLoadFlow applies the actions before running a load flow: the actions of the load flow are supported.
     * In DC, it only accepts the Woodbury (fast DC) actions and the ones which change injections.
     */
    @Override
    public boolean canSimulate(Action action, LoadFlowParameters parameters) {
        if (action instanceof PhaseTapChangerTapPositionAction || action instanceof TerminalsConnectionAction || action instanceof SwitchAction
            || action instanceof GeneratorAction || action instanceof LoadAction) {
            return true;
        }
        if (action instanceof HvdcAction hvdcAction) {
            if (hvdcAction.isAcEmulationEnabled().orElse(false) || hvdcAction.getDroop().isPresent() || hvdcAction.getP0().isPresent()) {
                // activating or tuning the AC emulation is not supported
                return false;
            }
            boolean deactivatesAcEmulation = hvdcAction.isAcEmulationEnabled().isPresent();
            if (!deactivatesAcEmulation && hvdcAction.getActivePowerSetpoint().isEmpty()) {
                return false;
            }
            // in DC, the AC emulation cannot be deactivated by an action if the load flow models it
            return !(deactivatesAcEmulation && parameters.isDc() && parameters.isHvdcAcEmulation());
        }
        if (action instanceof ShuntCompensatorPositionAction) {
            return !parameters.isDc();
        }
        return false;
    }

    @Override
    public boolean usesActionPool(SensitivityAnalysisParameters parameters) {
        // the cached model is rebuilt each time the elements the declared actions may operate change
        return isCacheUsed(parameters);
    }

    @Override
    public Run prepare(Network network, SensitivityAnalysisParameters parameters) {
        if (!isCacheUsed(parameters)) {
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
