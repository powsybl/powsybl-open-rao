/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.tests.steps;

import com.powsybl.openrao.virtualhubs.VirtualHubsConfiguration;
import com.powsybl.openrao.virtualhubs.json.JsonVirtualHubsConfiguration;
import com.powsybl.openrao.virtualhubs.xml.XmlVirtualHubsConfiguration;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.assertj.core.api.Assertions;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * @author Vincent Bochet {@literal <vincent.bochet at rte-france.com>}
 */
public class VirtualHubsSteps {
    private VirtualHubsConfiguration xmlConfiguration;
    private VirtualHubsConfiguration jsonConfiguration;

    @When("I load XML virtual hubs configuration file {string}")
    public void iLoadXmlVirtualHubs(String virtualHubsFilePath) throws FileNotFoundException {
        final InputStream xmlConfigInputStream = new FileInputStream(CommonTestData.getResourcesPath().concat(virtualHubsFilePath));
        xmlConfiguration = XmlVirtualHubsConfiguration.importConfiguration(xmlConfigInputStream);
    }

    @When("I export virtual hubs configuration to {string} as JSON")
    public void iExportJsonVirtualHubs(final String virtualHubsFileExportPath) throws IOException {
        try (FileOutputStream fileOutputStream = new FileOutputStream(CommonTestData.getResourcesPath().concat(virtualHubsFileExportPath))) {
            JsonVirtualHubsConfiguration.exportConfiguration(fileOutputStream, xmlConfiguration);
        }
    }

    @When("I load JSON virtual hubs configuration file {string}")
    public void iLoadJsonVirtualHubs(String virtualHubsFilePath) throws FileNotFoundException {
        final InputStream jsonConfigInputStream = new FileInputStream(CommonTestData.getResourcesPath().concat(virtualHubsFilePath));
        jsonConfiguration = JsonVirtualHubsConfiguration.importConfiguration(jsonConfigInputStream);
    }

    @Then("the XML and JSON virtual hubs configurations are equal")
    public void checkXmlAndJsonConfigurationEquality() {
        Assertions.assertThat(jsonConfiguration)
            .usingRecursiveComparison()
            .isEqualTo(xmlConfiguration);
    }
}

