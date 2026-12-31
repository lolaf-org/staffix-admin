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

import org.jspecify.annotations.Nullable;
import org.lolaf.staffix.admin.server.alerts.ActiveAlert;
import org.lolaf.staffix.admin.server.alerts.SessionProbe;
import org.lolaf.staffix.admin.server.dictionaries.DictionaryRef;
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

import java.util.List;
import java.util.Optional;

/**
 * Operations on a registered engine's sessions. Session operations act on the config the session runs: an
 * initiator's main or one of its backups. Failures are {@link GatewayException}s.
 */
public interface EngineGateway {

    /**
     * Sorted by group, then by session id within a group.
     */
    List<SessionGroup> listGroups(String engineId);

    SessionDetail getSession(SessionRef session);

    /**
     * The session's settings as a document of the engine's session settings schema, secret values masked.
     */
    JsonNode getSessionSettings(SessionRef session);

    /**
     * Replaces the session's settings; a value sent back masked keeps the session's. A live session keeps running on
     * its old settings until it next connects, unless {@code restart} restarts it on the new ones now.
     */
    void updateSessionSettings(SessionRef session, JsonNode settings, boolean restart);

    /**
     * Removes the session from the store holding its settings, which stops it.
     */
    void removeSession(SessionRef session);

    /**
     * Adds a session to one of the engine's session settings stores, which starts it.
     */
    void addSession(String engineId, String sessionSettingsStore, JsonNode settings);

    /**
     * The JSON Schema of the engine's session settings documents, each field described.
     */
    JsonNode getSessionSettingsSchema(String engineId);

    List<SessionSettingsStore> listSessionSettingsStores(String engineId);

    SessionComponents getSessionComponents(String engineId);

    /**
     * Every running session's meters, by the name of the config it runs.
     */
    List<SessionMeters> getMeters(String engineId);

    /**
     * The meters the engine itself publishes, such as its high availability ones; a meter is listed once registered.
     */
    List<Meter> getEngineMeters(String engineId);

    List<ApplicationSetting> getApplicationSettings(SessionRef session);

    /**
     * Every component the engine has now, by kind, with its settings, as staffix's HTTP connector serves them
     * ({@code GET components}), secrets masked.
     */
    JsonNode getComponents(String engineId);

    /**
     * The types of component the engine can add while it runs.
     */
    List<ComponentType> listComponentTypes(String engineId);

    /**
     * The JSON Schema of the documents of a type of component, each setting described, with its guide.
     *
     * @throws GatewayException not found for a type that does not describe itself, or that the engine does not have
     */
    JsonNode getComponentSchema(String engineId, String type);

    /**
     * A document of the component's schema, secrets masked and placeholders as written.
     */
    JsonNode getComponent(ComponentRef component);

    /**
     * Replaces a component in the engine and in the components store holding it.
     *
     * @param document           a masked secret, or a placeholder sent back as it was, keeps the component's value
     * @param restart            true restarts the live sessions using it now, false moves each when it next connects
     * @param acceptMessagesLoss true to replace a message store by one that does not store in the same place
     * @throws GatewayException a conflict when the engine refuses it, or when it is replaced but sessions failed to restart
     */
    void replaceComponent(ComponentRef component, JsonNode document, boolean restart, boolean acceptMessagesLoss);

    /**
     * @throws GatewayException a conflict while a session uses it, or when the engine cannot do without it
     */
    void removeComponent(ComponentRef component);

    /**
     * Starts a component and saves it to one of the engine's components stores; sessions can then name it.
     */
    void addComponent(String engineId, String componentsStore, JsonNode document);

    /**
     * Has the engine try a component without adding it.
     *
     * @param componentsStore whose placeholders the document can hold
     * @throws GatewayException if it does not work, saying why
     */
    ComponentTestResult testNewComponent(String engineId, String componentsStore, JsonNode document);

    /**
     * Has the engine try the replacement of a component without replacing it.
     *
     * @param document a masked secret, or a placeholder sent back as it was, is tried with the component's value
     * @throws GatewayException if it does not work, saying why
     */
    ComponentTestResult testReplacement(ComponentRef component, JsonNode document);

    void logon(SessionRef session);

    void logout(SessionRef session);

    void reset(SessionRef session, ResetMode mode);

    /**
     * Makes an initiator run another of its configs, its main or a backup.
     */
    void activate(SessionRef session, String configId);

    void setSeqNums(SessionRef session, @Nullable Long incoming, @Nullable Long outgoing);

    /**
     * Sends the messages in order, stopping at the first the engine refuses: those before it are sent.
     */
    void sendMessages(SessionRef session, List<String> messages, char separator, boolean possDup);

    /**
     * The dictionaries a config decodes with: one, or for FIXT the transport's then the application's. Unlike the
     * other operations, {@code config} names a config (an initiator's backup included), not a session.
     */
    List<DictionaryRef> getDictionaries(SessionRef config);

    byte[] getDictionaryXml(String engineId, String dictionaryId);

    /**
     * The engine's ongoing alerts, the worst first then the oldest; read again only when the engine reports a change.
     */
    List<ActiveAlert> listAlerts(String engineId);

    /**
     * The session's probes in the order they were added, each with its live state.
     */
    List<SessionProbe> getProbes(SessionRef session);

    /**
     * Asks the probe's evaluator to end its ongoing alert, which then clears at the engine's next evaluation tick.
     *
     * @throws GatewayException a conflict when the probe is not in alert or its evaluator refuses, as a polled
     *                          condition does
     */
    void clearAlert(SessionRef session, String probe);

    /**
     * The probes of an engine component, such as {@code ha}, with their live state.
     */
    List<SessionProbe> getComponentProbes(String engineId, String component);

    /**
     * @throws GatewayException a conflict when the probe is not in alert or its evaluator refuses
     */
    void clearComponentAlert(String engineId, String component, String probe);

    /**
     * Empty for an engine without high availability.
     */
    Optional<HaStatus> getHa(String engineId);

    /**
     * @throws GatewayException not found for an engine without high availability
     */
    List<HaSession> getHaSessions(String engineId);

    /**
     * @param successor the follower to hand leadership to, by node id; null lets the engine pick the most caught up sync
     *                  follower
     * @throws GatewayException a conflict when this node does not lead, rejected for a successor that is no follower
     */
    SwitchoverOutcome switchover(String engineId, @Nullable String successor);

    /**
     * False takes the node out of elections for maintenance.
     */
    void setElectable(String engineId, boolean electable);

    void resync(String engineId);

    void resyncSession(SessionRef session);
}
