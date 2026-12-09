/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.raoimpl.commons.marginevaluator.MarginEvaluator;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class FlowCnecSorting {

    private FlowCnecSorting() {
    }

    public static List<FlowCnec> sortByMargin(Set<FlowCnec> flowCnecs, Unit unit, MarginEvaluator marginEvaluator, FlowResult flowResult) {
        return sortByMargin(flowCnecs, unit, marginEvaluator, flowResult, false);
    }

    public static List<FlowCnec> sortByNegativeMargin(Set<FlowCnec> flowCnecs, Unit unit, MarginEvaluator marginEvaluator, FlowResult flowResult) {
        return sortByMargin(flowCnecs, unit, marginEvaluator, flowResult, true);
    }

    private record FlowCnecMargin(FlowCnec flowCnec, double margin) {
    }

    /**
     * The margin of each CNEC is computed once and sorted with it: looking it up in a map for each comparison costs a
     * comparison of CNECs each time.
     */
    private static List<FlowCnec> sortByMargin(Set<FlowCnec> flowCnecs, Unit unit, MarginEvaluator marginEvaluator, FlowResult flowResult, boolean onlyNegativeMargins) {
        List<FlowCnecMargin> margins = new ArrayList<>();
        for (FlowCnec flowCnec : flowCnecs) {
            if (flowCnec.isOptimized()) {
                double margin = marginEvaluator.getMargin(flowResult, flowCnec, unit);
                if (!onlyNegativeMargins || margin < 0) {
                    margins.add(new FlowCnecMargin(flowCnec, margin));
                }
            }
        }
        // stable sort: CNECs with the same margin stay in the order of the set
        margins.sort(Comparator.comparingDouble(FlowCnecMargin::margin));
        List<FlowCnec> sortedFlowCnecs = new ArrayList<>(margins.size());
        for (FlowCnecMargin flowCnecMargin : margins) {
            sortedFlowCnecs.add(flowCnecMargin.flowCnec());
        }
        return Collections.unmodifiableList(sortedFlowCnecs);
    }
}
