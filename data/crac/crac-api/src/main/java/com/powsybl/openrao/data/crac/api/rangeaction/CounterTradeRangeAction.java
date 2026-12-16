/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.api.rangeaction;

import com.google.common.annotations.Beta;
import com.powsybl.glsk.commons.ZonalData;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.CounterTradeGeneratorOrdering;
import com.powsybl.openrao.commons.MeritOrderGlsk;
import com.powsybl.openrao.data.crac.api.ConnectedArea;

import java.util.List;
import java.util.Map;

/**
 * @author Gabriel Plante {@literal <gabriel.plante_externe at rte-france.com>}
 */
@Beta
public interface CounterTradeRangeAction extends StandardRangeAction<CounterTradeRangeAction> {

    /**
     * Get the area id
     */
    String getAreaId();

    /**
     * Get connected areas
     */
    List<ConnectedArea> getConnectedAreas();

    /**
     * Computes and sets a merit-order generator ordering.
     * Temporary entry point, used by the functional tests until merit-order GLSKs can be read from the GLSK provider.
     */
    void computeGeneratorOrdering(MeritOrderGlsk meritOrderGlsk, Network network);

    /**
     * Set the Glsk
     */
    void setGlsk(ZonalData<SensitivityVariableSet> glsk);

    void setGlsk(Map<String, Double> weights);

    /**
     * Get the Glsk
     */
    Map<String, Map<String, Double>> getGlsk();

    /**
     * Get the generator ordering, which freezes the generators' targetP of the network it was computed on.
     * apply() throws if the network moved away from these frozen values: a different network needs a new ordering.
     */
    CounterTradeGeneratorOrdering getGeneratorOrdering();

    /**
     * Set the GLSK weights of the area and the generator ordering computed from them, together.
     * Not part of the imported CRAC: the RAO fills them at initialisation from the RaoInput GLSK and the network.
     */
    void initCounterTrading(Map<String, Double> weights, CounterTradeGeneratorOrdering generatorOrdering);

}

