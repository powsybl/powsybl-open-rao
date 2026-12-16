/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.google.auto.service.AutoService;
import com.powsybl.action.Action;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.loadflow.LoadFlowParameters;

/**
 * The {@link MockSensiProvider} "simulates" the tap changes of phase tap changers and the topological actions.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
@AutoService(SensitivityProviderSupport.class)
public class MockSensiSupport implements SensitivityProviderSupport {

    static final String PROVIDER = "MockSensi";

    @Override
    public String getProviderName() {
        return PROVIDER;
    }

    @Override
    public boolean canSimulate(Action action, LoadFlowParameters parameters) {
        return action instanceof PhaseTapChangerTapPositionAction || action instanceof TerminalsConnectionAction || action instanceof SwitchAction;
    }
}
