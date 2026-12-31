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
import org.jspecify.annotations.Nullable;
import org.lolaf.staffix.admin.server.audit.AuditLog;
import org.lolaf.staffix.admin.server.sessions.SettingsChanges;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.function.Supplier;

/**
 * Every change and test is audited, by the names of the settings it changes and never their values.
 */
@RestController
@RequestMapping("/api/engines/{engineId}")
@RequiredArgsConstructor
public class EngineComponentsController {

    private static final String WRITER = "hasRole('WRITER')";
    private static final String COMPONENT = "/components/{kind}/{instanceId}";
    private static final String DEFAULT_INSTANCE_ID = "default";

    /**
     * What the telemetry placeholders resolve to, which only this server needs.
     */
    private static final String RESOLVED_TELEMETRY = "resolvedTelemetry";

    private final EngineGateway gateway;
    private final AuditLog auditLog;

    /**
     * As the engine describes them: their settings are those of its staffix version. What a placeholder resolves to is
     * left out.
     */
    @GetMapping("/components")
    public JsonNode getComponents(@PathVariable String engineId) {
        JsonNode components = gateway.getComponents(engineId).deepCopy();
        components.findParents(RESOLVED_TELEMETRY).forEach(settings -> ((ObjectNode) settings).remove(RESOLVED_TELEMETRY));
        return components;
    }

    @GetMapping("/schemas/components")
    public List<ComponentType> listComponentTypes(@PathVariable String engineId) {
        return gateway.listComponentTypes(engineId);
    }

    /**
     * The JSON Schema of a component's document, with its guide; not found for a type that does not describe itself.
     */
    @GetMapping("/schemas/components/{type}")
    public JsonNode getComponentSchema(@PathVariable String engineId, @PathVariable String type) {
        return gateway.getComponentSchema(engineId, type);
    }

    /**
     * The document of a component that can change while the engine runs; secret values masked, placeholders as written.
     *
     * @param type needed only to tell apart session plugins of different types sharing an instance id
     */
    @GetMapping(COMPONENT)
    public JsonNode getComponent(@PathVariable String engineId, @PathVariable String kind, @PathVariable String instanceId,
                                 @RequestParam(required = false) @Nullable String type) {
        return gateway.getComponent(ComponentRef.of(engineId, kind, instanceId, type));
    }

    /**
     * A value sent back masked keeps the component's.
     *
     * @param restart            required, so that no change interrupts a live session unasked
     * @param acceptMessagesLoss needed to replace a message store by one that does not store in the same place
     */
    @PreAuthorize(WRITER)
    @PutMapping(COMPONENT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replaceComponent(@PathVariable String engineId, @PathVariable String kind, @PathVariable String instanceId,
                                 @RequestParam(required = false) @Nullable String type, @RequestParam boolean restart,
                                 @RequestParam(defaultValue = "false") boolean acceptMessagesLoss, @RequestBody JsonNode document) {
        ComponentRef component = ComponentRef.of(engineId, kind, instanceId, type);
        String operation = "replace " + component + (restart ? " and restart its sessions" : "")
                + (acceptMessagesLoss ? ", accepting the loss of messages" : "");
        JsonNode current = auditLog.recordFailure(engineId, operation, () -> gateway.getComponent(component));
        auditLog.record(engineId, operation + ": " + SettingsChanges.describe(current, document),
                () -> gateway.replaceComponent(component, document, restart, acceptMessagesLoss));
    }

    /**
     * Tries a replacement without replacing the component. A value sent back masked is tried as the component's.
     */
    @PreAuthorize(WRITER)
    @PostMapping(COMPONENT + "/test")
    public ComponentTestResult testReplacement(@PathVariable String engineId, @PathVariable String kind, @PathVariable String instanceId,
                                               @RequestParam(required = false) @Nullable String type, @RequestBody JsonNode document) {
        ComponentRef component = ComponentRef.of(engineId, kind, instanceId, type);
        String operation = "test " + component;
        JsonNode current = auditLog.recordFailure(engineId, operation, () -> gateway.getComponent(component));
        return auditTest(engineId, operation + ": " + SettingsChanges.describe(current, document), () -> gateway.testReplacement(component, document));
    }

    @PreAuthorize(WRITER)
    @DeleteMapping(COMPONENT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeComponent(@PathVariable String engineId, @PathVariable String kind, @PathVariable String instanceId,
                                @RequestParam(required = false) @Nullable String type) {
        ComponentRef component = ComponentRef.of(engineId, kind, instanceId, type);
        auditLog.record(engineId, "remove " + component, () -> gateway.removeComponent(component));
    }

    @PreAuthorize(WRITER)
    @PostMapping("/components-stores/{componentsStore}/components")
    @ResponseStatus(HttpStatus.CREATED)
    public void addComponent(@PathVariable String engineId, @PathVariable String componentsStore, @RequestBody JsonNode document) {
        auditLog.record(engineId, "add " + describe(document) + " to components store " + componentsStore,
                () -> gateway.addComponent(engineId, componentsStore, document));
    }

    /**
     * Tries a component without adding it.
     */
    @PreAuthorize(WRITER)
    @PostMapping("/components-stores/{componentsStore}/components/test")
    public ComponentTestResult testNewComponent(@PathVariable String engineId, @PathVariable String componentsStore, @RequestBody JsonNode document) {
        return auditTest(engineId, "test " + describe(document) + " for components store " + componentsStore,
                () -> gateway.testNewComponent(engineId, componentsStore, document));
    }

    /**
     * Audited although nothing changes, as the engine may send the component's secrets to the address being tried.
     */
    private ComponentTestResult auditTest(String engineId, String operation, Supplier<ComponentTestResult> test) {
        return auditLog.record(engineId, operation, test, result -> operation);
    }

    private static String describe(JsonNode document) {
        return document.path("type").asString("?") + " '" + instanceIdOf(document) + "'";
    }

    /**
     * A wrapper has no instance id setting: its id is that of the component it holds.
     */
    private static String instanceIdOf(JsonNode document) {
        if (document.has("instanceId")) {
            return document.path("instanceId").asString(DEFAULT_INSTANCE_ID);
        }
        return document.valueStream()
                .filter(held -> held.path("type").isString())
                .findFirst()
                .map(EngineComponentsController::instanceIdOf)
                .orElse(DEFAULT_INSTANCE_ID);
    }
}
