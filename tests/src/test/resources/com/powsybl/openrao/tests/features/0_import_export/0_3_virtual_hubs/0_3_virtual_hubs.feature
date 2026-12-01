# Copyright (c) 2026, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 0.3.1: Virtual hubs files tests
  This feature covers the import of an XML VirtualHubs file, the export of the VirtualHubs configuration in JSON
  and the import of the previously exported JSON configuration.

  @fast @virtual-hubs
  Scenario: 0.3.1: Virtual hubs xml->json->json conversion
    When I load XML virtual hubs configuration file "virtualhubs/roundtrip_virtualhubsconfig.xml"
    And I export virtual hubs configuration to "virtualhubs/roundtrip_virtualhubsconfig.json" as JSON
    And I load JSON virtual hubs configuration file "virtualhubs/roundtrip_virtualhubsconfig.json"
    Then the XML and JSON virtual hubs configurations are equal