/*
 * Copyright © 2026 Lolaf.org
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.lolaf.staffix.admin.server.engines;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@RestController
@RequestMapping("/api/engines/{engineId}/components")
@RequiredArgsConstructor
public class EngineComponentsController {

    /**
     * What the telemetry placeholders resolve to, which only this server needs.
     */
    private static final String RESOLVED_TELEMETRY = "resolvedTelemetry";

    private final EngineGateway gateway;

    /**
     * As the engine describes them: their settings are those of its staffix version. What a placeholder resolves to is
     * left out.
     */
    @GetMapping
    public JsonNode getComponents(@PathVariable String engineId) {
        JsonNode components = gateway.getComponents(engineId).deepCopy();
        components.findParents(RESOLVED_TELEMETRY).forEach(settings -> ((ObjectNode) settings).remove(RESOLVED_TELEMETRY));
        return components;
    }
}
