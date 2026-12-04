# Copyright (c) 2026, RTE (http://www.rte-france.com)
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

Feature: 0.3.1: Virtual hubs files tests
  This feature covers the import of an XML VirtualHubs file, the export of the VirtualHubs configuration in JSON
  and the import of the previously exported JSON configuration.

  @fast @virtual-hubs
  Scenario: 0.3.1.1: Virtual hubs XML and JSON conversions
    Given XML virtual hubs configuration file is "virtualhubs/roundtrip_virtualhubsconfig.xml"
    Given JSON virtual hubs configuration file is "virtualhubs/roundtrip_virtualhubsconfig.json"
    When I load virtual hubs configurations
    Then the XML and JSON virtual hubs configurations are equal

  @fast @virtual-hubs
  Scenario: 0.3.1.2: JSON round-trip
  This scenario ensures that the JSON virtual hubs exporter is consistent.
    Given JSON virtual hubs configuration file is "virtualhubs/roundtrip_virtualhubsconfig.json"
    When I load virtual hubs configurations
    When I round trip JSON virtual hubs configurations
    Then the both JSON virtual hubs configurations are equal