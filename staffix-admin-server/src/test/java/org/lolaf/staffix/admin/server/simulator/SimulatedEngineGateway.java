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
package org.lolaf.staffix.admin.server.simulator;

import org.jspecify.annotations.Nullable;
import org.lolaf.staffix.admin.server.alerts.ActiveAlert;
import org.lolaf.staffix.admin.server.alerts.SessionProbe;
import org.lolaf.staffix.admin.server.dictionaries.DictionaryRef;
import org.lolaf.staffix.admin.server.engines.ComponentRef;
import org.lolaf.staffix.admin.server.engines.ComponentTestResult;
import org.lolaf.staffix.admin.server.engines.ComponentType;
import org.lolaf.staffix.admin.server.engines.EngineGateway;
import org.lolaf.staffix.admin.server.engines.GatewayException;
import org.lolaf.staffix.admin.server.engines.SessionRef;
import org.lolaf.staffix.admin.server.ha.HaSession;
import org.lolaf.staffix.admin.server.ha.HaStatus;
import org.lolaf.staffix.admin.server.ha.SwitchoverOutcome;
import org.lolaf.staffix.admin.server.sessions.ApplicationSetting;
import org.lolaf.staffix.admin.server.sessions.ResetMode;
import org.lolaf.staffix.admin.server.sessions.SessionDetail;
import org.lolaf.staffix.admin.server.sessions.SessionGroup;
import org.lolaf.staffix.admin.server.metrics.Meter;
import org.lolaf.staffix.admin.server.metrics.SessionMeters;
import org.lolaf.staffix.admin.server.sessions.SessionComponents;
import org.lolaf.staffix.admin.server.sessions.SessionSettingsStore;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

class SimulatedEngineGateway implements EngineGateway {

    private static final String CLEARABLE_PROBE = "large-order";

    private static final String MONITORING_PLUGIN_TYPE = "org.lolaf.staffix.api.monitoring.FixSessionsMonitoringManager";

    private final Map<String, SimulatedEngine> engines;
    private final SimulatedDictionary dictionary = new SimulatedDictionary();

    SimulatedEngineGateway(List<SimulatedEngine> engines) {
        this.engines = engines.stream().collect(Collectors.toUnmodifiableMap(e -> e.engineId, Function.identity()));
    }

    Collection<SimulatedEngine> engines() {
        return engines.values();
    }

    SimulatedEngine engine(String engineId) {
        SimulatedEngine engine = engines.get(engineId);
        if (engine == null) {
            throw GatewayException.unknownEngine(engineId);
        }
        return engine;
    }

    /**
     * What the simulated metrics and logs cover: the running configs of the scope. A config that exists but does not
     * run yields nothing, as a real backend holds nothing for it.
     */
    List<SimulatedSession> runningConfigs(String engineId, @Nullable String group, @Nullable String configId) {
        SimulatedEngine engine = engine(engineId);
        if (configId != null && !engine.hasConfig(group, configId)) {
            throw GatewayException.unknownSession(SessionRef.of(engineId, group, configId));
        }
        return engine.runningConfigs().stream()
                .filter(s -> group == null || s.group.equals(group))
                .filter(s -> configId == null || s.id.equals(configId))
                .toList();
    }


    @Override
    public List<SessionGroup> listGroups(String engineId) {
        return engine(engineId).listGroups();
    }

    @Override
    public SessionDetail getSession(SessionRef session) {
        return engine(session.getEngineId()).getSession(session);
    }

    @Override
    public JsonNode getSessionSettings(SessionRef session) {
        return engine(session.getEngineId()).getSessionSettings(session);
    }

    @Override
    public void updateSessionSettings(SessionRef session, JsonNode settings, boolean restart) {
        engine(session.getEngineId()).updateSessionSettings(session, settings, restart);
    }

    @Override
    public void removeSession(SessionRef session) {
        engine(session.getEngineId()).removeSession(session);
    }

    @Override
    public void addSession(String engineId, String sessionSettingsStore, JsonNode settings) {
        engine(engineId);
        throw GatewayException.rejected("The simulator does not add sessions");
    }

    @Override
    public JsonNode getSessionSettingsSchema(String engineId) {
        engine(engineId);
        return JsonNodeFactory.instance.objectNode().put("type", "object");
    }

    @Override
    public List<SessionSettingsStore> listSessionSettingsStores(String engineId) {
        engine(engineId);
        return List.of(SessionSettingsStore.builder().instanceId(SimulatedEngine.SETTINGS_STORE).build());
    }

    @Override
    public List<SessionMeters> getMeters(String engineId) {
        return engine(engineId).meters();
    }

    @Override
    public List<Meter> getEngineMeters(String engineId) {
        engine(engineId);
        return List.of();
    }

    @Override
    public SessionComponents getSessionComponents(String engineId) {
        JsonNode emitters = getComponents(engineId);
        SessionComponents.SessionComponentsBuilder components = SessionComponents.builder()
                .applicationFactory(SessionComponents.ApplicationFactory.builder().instanceId("default").applicationId("default").build())
                .messagesStore("default")
                .messagesPipeline("default")
                .alertsPublisher("default");
        emitters.path("messagesLoggers").forEach(logger -> components.messagesLogger(logger.path("instanceId").asString()));
        emitters.path("sessionsPlugins").forEach(plugin -> components.sessionsPlugin(SessionComponents.SessionsPlugin.builder()
                .instanceId(plugin.path("instanceId").asString())
                .pluginType(MONITORING_PLUGIN_TYPE)
                .build()));
        return components.build();
    }

    @Override
    public List<ApplicationSetting> getApplicationSettings(SessionRef session) {
        engine(session.getEngineId()).getSession(session);
        return List.of();
    }

    @Override
    public JsonNode getComponents(String engineId) {
        return engine(engineId).getComponents();
    }

    @Override
    public List<ComponentType> listComponentTypes(String engineId) {
        engine(engineId);
        return List.of(ComponentType.builder().type("MemoryMessageStoreSettings").kind("messages-store").described(true).build());
    }

    @Override
    public JsonNode getComponentSchema(String engineId, String type) {
        engine(engineId);
        return JsonNodeFactory.instance.objectNode().put("type", "object");
    }

    @Override
    public JsonNode getComponent(ComponentRef component) {
        engine(component.getEngineId());
        throw GatewayException.notFound("The simulator has no " + component + " that can change");
    }

    @Override
    public void replaceComponent(ComponentRef component, JsonNode document, boolean restart, boolean acceptMessagesLoss) {
        getComponent(component);
    }

    @Override
    public void removeComponent(ComponentRef component) {
        getComponent(component);
    }

    @Override
    public void addComponent(String engineId, String componentsStore, JsonNode document) {
        engine(engineId);
        throw GatewayException.rejected("The simulator does not add components");
    }

    @Override
    public ComponentTestResult testNewComponent(String engineId, String componentsStore, JsonNode document) {
        engine(engineId);
        return ComponentTestResult.builder().build();
    }

    @Override
    public ComponentTestResult testReplacement(ComponentRef component, JsonNode document) {
        getComponent(component);
        return ComponentTestResult.builder().build();
    }

    @Override
    public void logon(SessionRef session) {
        engine(session.getEngineId()).logon(session);
    }

    @Override
    public void logout(SessionRef session) {
        engine(session.getEngineId()).logout(session);
    }

    @Override
    public void reset(SessionRef session, ResetMode mode) {
        engine(session.getEngineId()).reset(session, mode);
    }

    @Override
    public void activate(SessionRef session, String configId) {
        engine(session.getEngineId()).activate(session, configId);
    }

    @Override
    public void setSeqNums(SessionRef session, @Nullable Long incoming, @Nullable Long outgoing) {
        engine(session.getEngineId()).setSeqNums(session, incoming, outgoing);
    }

    @Override
    public void sendMessages(SessionRef session, List<String> messages, char separator, boolean possDup) {
        for (int i = 0; i < messages.size(); i++) {
            try {
                engine(session.getEngineId()).sendMessage(session, messages.get(i), separator, possDup);
            } catch (GatewayException e) {
                if (messages.size() == 1) {
                    throw e;
                }
                String detail = "Message " + (i + 1) + " of " + messages.size() + ": " + e.getBody().getDetail();
                throw e.getStatusCode().value() == 400 ? GatewayException.invalid(detail) : GatewayException.rejected(detail);
            }
        }
    }

    @Override
    public List<DictionaryRef> getDictionaries(SessionRef config) {
        if (!engine(config.getEngineId()).hasConfig(config.getGroup(), config.getSessionId())) {
            throw GatewayException.unknownSession(config);
        }
        return List.of(dictionary.ref());
    }

    @Override
    public byte[] getDictionaryXml(String engineId, String dictionaryId) {
        engine(engineId);
        if (!dictionaryId.equals(dictionary.ref().getId())) {
            throw GatewayException.unknownDictionary(engineId, dictionaryId);
        }
        return dictionary.xml();
    }

    @Override
    public List<ActiveAlert> listAlerts(String engineId) {
        return List.of();
    }

    @Override
    public List<SessionProbe> getProbes(SessionRef session) {
        return List.of();
    }

    @Override
    public List<SessionProbe> getComponentProbes(String engineId, String component) {
        return List.of();
    }

    @Override
    public void clearComponentAlert(String engineId, String component, String probe) {
        throw GatewayException.rejected("Probe " + probe + " is not in alert, or its alert cannot be cleared by hand");
    }

    @Override
    public Optional<HaStatus> getHa(String engineId) {
        engine(engineId);
        return Optional.empty();
    }

    @Override
    public List<HaSession> getHaSessions(String engineId) {
        throw noHighAvailability(engineId);
    }

    @Override
    public SwitchoverOutcome switchover(String engineId, @Nullable String successor) {
        throw noHighAvailability(engineId);
    }

    @Override
    public void setElectable(String engineId, boolean electable) {
        throw noHighAvailability(engineId);
    }

    @Override
    public void resync(String engineId) {
        throw noHighAvailability(engineId);
    }

    @Override
    public void resyncSession(SessionRef session) {
        throw noHighAvailability(session.getEngineId());
    }

    private GatewayException noHighAvailability(String engineId) {
        engine(engineId);
        return GatewayException.notFound("This engine has no high availability");
    }

    /**
     * Accepts {@link #CLEARABLE_PROBE}, refuses {@code session-down} as staffix refuses a polled condition, and knows
     * no other probe.
     */
    @Override
    public void clearAlert(SessionRef session, String probe) {
        engine(session.getEngineId()).getSession(session);
        if (probe.equals("session-down")) {
            throw GatewayException.rejected("Probe session-down is not in alert, or its alert cannot be cleared by hand");
        }
        if (!probe.equals(CLEARABLE_PROBE)) {
            throw GatewayException.notFound("No probe named " + probe);
        }
    }
}
