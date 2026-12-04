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
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.assertj.core.api.Assertions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * @author Vincent Bochet {@literal <vincent.bochet at rte-france.com>}
 */
public class VirtualHubsSteps {
    private VirtualHubsConfiguration xmlConfiguration;
    private VirtualHubsConfiguration jsonConfiguration;
    private VirtualHubsConfiguration roundTripJsonConfiguration;
    private String xmlVirtualHubsFilePath;
    private String jsonVirtualHubsFilePath;

    @Given("XML virtual hubs configuration file is {string}")
    public void xmlVirtualHubsConfigurationFileIs(String virtualHubsFilePath) {
        xmlVirtualHubsFilePath = virtualHubsFilePath;
    }

    @Given("JSON virtual hubs configuration file is {string}")
    public void jsonlVirtualHubsConfigurationFileIs(String virtualHubsFilePath) {
        jsonVirtualHubsFilePath = virtualHubsFilePath;
    }

    @When("I load virtual hubs configurations")
    public void iLoadVirtualHubsConfigurations() throws IOException {
        // load XML virtual hubs configurations
        if (xmlVirtualHubsFilePath != null) {
            try (InputStream xmlConfigInputStream = new FileInputStream(CommonTestData.getResourcesPath().concat(xmlVirtualHubsFilePath))) {
                xmlConfiguration = XmlVirtualHubsConfiguration.importConfiguration(xmlConfigInputStream);
            }
        }

        // load JSON virtual hubs configurations
        if (jsonVirtualHubsFilePath != null) {
            try (InputStream jsonConfigInputStream = new FileInputStream(CommonTestData.getResourcesPath().concat(jsonVirtualHubsFilePath))) {
                jsonConfiguration = JsonVirtualHubsConfiguration.importConfiguration(jsonConfigInputStream);
            }
        }
    }

    @When("I round trip JSON virtual hubs configurations")
    public void roundTripJsonVirtualHubsConfigurations() throws IOException {
        Assertions.assertThat(jsonConfiguration).isNotNull();
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            JsonVirtualHubsConfiguration.exportConfiguration(outputStream, jsonConfiguration);
            try (InputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray())) {
                roundTripJsonConfiguration = JsonVirtualHubsConfiguration.importConfiguration(inputStream);
            }
        }
    }

    @Then("the XML and JSON virtual hubs configurations are equal")
    public void checkXmlAndJsonConfigurationsEquality() {
        Assertions.assertThat(jsonConfiguration)
            .usingRecursiveComparison()
            .isEqualTo(xmlConfiguration);
    }

    @Then("the both JSON virtual hubs configurations are equal")
    public void checkJsonConfigurationsEquality() {
        Assertions.assertThat(jsonConfiguration)
            .usingRecursiveComparison()
            .isEqualTo(roundTripJsonConfiguration);
    }
}

