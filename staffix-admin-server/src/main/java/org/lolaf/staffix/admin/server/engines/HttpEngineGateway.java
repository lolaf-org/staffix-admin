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
import org.lolaf.staffix.admin.server.AdminProperties;
import org.lolaf.staffix.admin.server.alerts.ActiveAlert;
import org.lolaf.staffix.admin.server.alerts.AlertLevel;
import org.lolaf.staffix.admin.server.alerts.SessionProbe;
import org.lolaf.staffix.admin.server.dictionaries.DictionaryRef;
import org.lolaf.staffix.admin.server.ha.HaSession;
import org.lolaf.staffix.admin.server.ha.HaStatus;
import org.lolaf.staffix.admin.server.ha.SwitchoverOutcome;
import org.lolaf.staffix.admin.server.sessions.CompIds;
import org.lolaf.staffix.admin.server.sessions.FixIdentity;
import org.lolaf.staffix.admin.server.sessions.ApplicationSetting;
import org.lolaf.staffix.admin.server.sessions.ResetMode;
import org.lolaf.staffix.admin.server.sessions.SessionConfig;
import org.lolaf.staffix.admin.server.sessions.SessionDesiredState;
import org.lolaf.staffix.admin.server.sessions.SessionDetail;
import org.lolaf.staffix.admin.server.sessions.SessionGroup;
import org.lolaf.staffix.admin.server.sessions.SessionStatus;
import org.lolaf.staffix.admin.server.sessions.SessionSummary;
import org.lolaf.staffix.admin.server.metrics.Meter;
import org.lolaf.staffix.admin.server.metrics.SessionMeters;
import org.lolaf.staffix.admin.server.sessions.SessionComponents;
import org.lolaf.staffix.admin.server.sessions.SessionSettingsStore;
import org.lolaf.staffix.admin.server.sessions.SessionType;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.util.StringUtils;

/**
 * Calls the engines' HTTP admin connectors, version {@value #API_VERSION} of their API, with the token each announced.
 */
@Component
class HttpEngineGateway implements EngineGateway {

    /**
     * Every open page polls its engines every 2s; within this window all of them share one status call, so the
     * engine's work does not grow with the number of viewers.
     */
    static final Duration STATUS_FRESH = Duration.ofSeconds(1);
    /**
     * A component may wait for a database to start, or for what it still has to write to stop, and a session's change or a
     * component's test waits for it: given up on before, a change still going ahead would be reported as failed.
     */
    static final Duration CHANGE_TIMEOUT = Duration.ofMinutes(1);
    static final String API_VERSION = "v1";
    private static final Set<String> KNOWN_METER_TYPES = Arrays.stream(Meter.Type.values()).map(Enum::name).collect(Collectors.toSet());

    private final EngineRegistry registry;
    private final AdminProperties properties;
    private final SslBundles sslBundles;
    private final RestClient.Builder clientBuilder;
    private final RestClient client;
    private final RestClient changeClient;
    private final Map<Duration, RestClient> clientsByReadTimeout;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final Map<String, CachedStatus> statuses;

    HttpEngineGateway(EngineRegistry registry, AdminProperties properties, SslBundles sslBundles, RestClient.Builder builder,
                      JsonMapper jsonMapper, Clock clock) {
        this.registry = registry;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.properties = properties;
        this.sslBundles = sslBundles;
        this.clientBuilder = builder;
        this.client = builder.clone().requestFactory(EngineRequestFactory.create(properties, sslBundles)).build();
        this.changeClient = clientWaiting(CHANGE_TIMEOUT);
        this.clientsByReadTimeout = new ConcurrentHashMap<>();
        this.statuses = new ConcurrentHashMap<>();
    }

    @Override
    public List<SessionGroup> listGroups(String engineId) {
        Map<String, SessionGroup.SessionGroupBuilder> groups = new TreeMap<>();
        sessions(engineId).stream()
                .sorted(Comparator.comparing((EngineSession session) -> session.status().getGroup())
                        .thenComparing(session -> session.status().getName()))
                .forEach(session -> groups.computeIfAbsent(session.status().getGroup(), group -> SessionGroup.builder().group(group))
                        .session(summary(session)));
        return groups.values().stream().map(SessionGroup.SessionGroupBuilder::build).toList();
    }

    @Override
    public SessionDetail getSession(SessionRef session) {
        EngineSession engineSession = session(session);
        SessionDetail.SessionDetailBuilder detail = SessionDetail.builder()
                .summary(summary(engineSession))
                .incomingSeqNum(engineSession.status().getIncomingSeqNum())
                .outgoingSeqNum(engineSession.status().getOutgoingSeqNum())
                .sessionSettingsStore(engineSession.description().getSessionSettingsStore());
        engineSession.description().getConfigs().forEach(config -> detail.config(SessionConfig.builder()
                .id(config.getName())
                .connectAddresses(config.getConnectAddresses())
                .build()));
        return detail.build();
    }

    @Override
    public JsonNode getSessionSettings(SessionRef session) {
        return call(session.getEngineId(), HttpMethod.GET, sessionPath(session, "settings"), null, JsonNode.class);
    }

    @Override
    public void updateSessionSettings(SessionRef session, JsonNode settings, boolean restart) {
        operate(changeClient, session.getEngineId(), HttpMethod.PUT, sessionPath(session, "settings"), "restart=" + restart, settings);
    }

    @Override
    public void removeSession(SessionRef session) {
        operate(changeClient, session.getEngineId(), HttpMethod.DELETE, sessionPath(session, "settings"), null, null);
    }

    @Override
    public void addSession(String engineId, String sessionSettingsStore, JsonNode settings) {
        operate(changeClient, engineId, HttpMethod.POST, List.of("session-settings-stores", sessionSettingsStore, "sessions"), null, settings);
    }

    @Override
    public JsonNode getSessionSettingsSchema(String engineId) {
        return call(engineId, HttpMethod.GET, List.of("schemas", "session-settings"), null, JsonNode.class);
    }

    @Override
    public List<SessionSettingsStore> listSessionSettingsStores(String engineId) {
        return List.of(call(engineId, HttpMethod.GET, List.of("session-settings-stores"), null, SessionSettingsStore[].class));
    }

    /**
     * A meter of a type this console does not know, from a newer engine, is left out rather than failing the whole
     * listing, which would hide every meter of the engine; the same for {@link #getEngineMeters}.
     */
    @Override
    public List<SessionMeters> getMeters(String engineId) {
        JsonNode sessions = call(engineId, HttpMethod.GET, List.of("sessions", "meters"), null, JsonNode.class);
        for (JsonNode session : sessions) {
            if (session.path("meters") instanceof ArrayNode meters) {
                removeUnknownTypes(meters);
            }
        }
        return List.of(jsonMapper.treeToValue(sessions, SessionMeters[].class));
    }

    @Override
    public List<Meter> getEngineMeters(String engineId) {
        JsonNode meters = call(engineId, HttpMethod.GET, List.of("engine", "meters"), null, JsonNode.class);
        if (meters instanceof ArrayNode known) {
            removeUnknownTypes(known);
        }
        return List.of(jsonMapper.treeToValue(meters, Meter[].class));
    }

    private static void removeUnknownTypes(ArrayNode meters) {
        for (int i = meters.size() - 1; i >= 0; i--) {
            if (!KNOWN_METER_TYPES.contains(meters.get(i).path("type").asString(""))) {
                meters.remove(i);
            }
        }
    }

    @Override
    public SessionComponents getSessionComponents(String engineId) {
        return call(engineId, HttpMethod.GET, List.of("session-components"), null, SessionComponents.class);
    }

    @Override
    public List<ApplicationSetting> getApplicationSettings(SessionRef session) {
        return List.of(call(session.getEngineId(), HttpMethod.GET, sessionPath(session, "application-settings"), null,
                ApplicationSetting[].class));
    }

    @Override
    public JsonNode getComponents(String engineId) {
        return call(engineId, HttpMethod.GET, List.of("components"), null, JsonNode.class);
    }

    @Override
    public List<ComponentType> listComponentTypes(String engineId) {
        return List.of(call(engineId, HttpMethod.GET, List.of("schemas", "components"), null, ComponentType[].class));
    }

    @Override
    public JsonNode getComponentSchema(String engineId, String type) {
        return call(engineId, HttpMethod.GET, List.of("schemas", "components", type), null, JsonNode.class);
    }

    @Override
    public JsonNode getComponent(ComponentRef component) {
        return call(client, component.getEngineId(), HttpMethod.GET, componentPath(component), typeQuery(component).orElse(null), null, JsonNode.class);
    }

    @Override
    public void replaceComponent(ComponentRef component, JsonNode document, boolean restart, boolean acceptMessagesLoss) {
        String query = "restart=" + restart + "&acceptMessagesLoss=" + acceptMessagesLoss + typeQuery(component).map(type -> "&" + type).orElse("");
        operate(changeClient, component.getEngineId(), HttpMethod.PUT, componentPath(component), query, document);
    }

    @Override
    public void removeComponent(ComponentRef component) {
        operate(changeClient, component.getEngineId(), HttpMethod.DELETE, componentPath(component), typeQuery(component).orElse(null), null);
    }

    @Override
    public void addComponent(String engineId, String componentsStore, JsonNode document) {
        operate(changeClient, engineId, HttpMethod.POST, List.of("components-stores", componentsStore, "components"), null, document);
    }

    @Override
    public ComponentTestResult testNewComponent(String engineId, String componentsStore, JsonNode document) {
        return call(changeClient, engineId, HttpMethod.POST, List.of("components-stores", componentsStore, "components", "test"), null, document,
                ComponentTestResult.class);
    }

    @Override
    public ComponentTestResult testReplacement(ComponentRef component, JsonNode document) {
        return call(changeClient, component.getEngineId(), HttpMethod.POST, componentPath(component, "test"), typeQuery(component).orElse(null),
                document, ComponentTestResult.class);
    }

    private static List<String> componentPath(ComponentRef component, String... operation) {
        return Stream.concat(Stream.of("components", component.getKind(), component.getInstanceId()), Stream.of(operation)).toList();
    }

    private static Optional<String> typeQuery(ComponentRef component) {
        return Optional.ofNullable(component.getType()).map(type -> "type=" + UriUtils.encode(type, StandardCharsets.UTF_8));
    }

    @Override
    public void logon(SessionRef session) {
        operate(session.getEngineId(), HttpMethod.POST, sessionPath(session, "logon"), null);
    }

    @Override
    public void logout(SessionRef session) {
        operate(session.getEngineId(), HttpMethod.POST, sessionPath(session, "logout"), null);
    }

    @Override
    public void clearAlert(SessionRef session, String probe) {
        operate(session.getEngineId(), HttpMethod.POST, sessionPath(session, "probes", probe, "clear"), null);
    }

    @Override
    public void reset(SessionRef session, ResetMode mode) {
        operate(session.getEngineId(), HttpMethod.POST, sessionPath(session, "reset"), Map.of("mode", mode.name()));
    }

    @Override
    public void activate(SessionRef session, String configId) {
        operate(changeClient, session.getEngineId(), HttpMethod.POST, sessionPath(session, "activate"), null, Map.of("config", configId));
    }

    @Override
    public void setSeqNums(SessionRef session, @Nullable Long incoming, @Nullable Long outgoing) {
        Map<String, Long> seqNums = new HashMap<>();
        if (incoming != null) {
            seqNums.put("incoming", incoming);
        }
        if (outgoing != null) {
            seqNums.put("outgoing", outgoing);
        }
        operate(session.getEngineId(), HttpMethod.PUT, sessionPath(session, "seqnums"), seqNums);
    }

    @Override
    public void sendMessages(SessionRef session, List<String> messages, char separator, boolean possDup) {
        operate(session.getEngineId(), HttpMethod.POST, sessionPath(session, "messages"),
                Map.of("messages", messages, "separator", String.valueOf(separator), "possDup", possDup));
    }

    @Override
    public List<DictionaryRef> getDictionaries(SessionRef config) {
        return sessions(config.getEngineId()).stream()
                .filter(session -> session.status().getGroup().equals(config.getGroup()))
                .flatMap(session -> session.description().getConfigs().stream())
                .filter(c -> c.getName().equals(config.getSessionId()))
                .findFirst()
                .orElseThrow(() -> GatewayException.unknownSession(config))
                .getDictionaries().stream()
                .map(dictionary -> DictionaryRef.of(dictionary.getId(), dictionary.getHash()))
                .toList();
    }

    @Override
    public byte[] getDictionaryXml(String engineId, String dictionaryId) {
        return call(engineId, HttpMethod.GET, List.of("dictionaries", dictionaryId), null, byte[].class);
    }

    @Override
    public List<ActiveAlert> listAlerts(String engineId) {
        List<EngineSession> sessions = sessions(engineId);
        Set<List<String>> listed = sessions.stream()
                .map(session -> List.of(session.status().getGroup(), session.status().getName()))
                .collect(Collectors.toSet());
        return Stream.concat(
                        sessions.stream().flatMap(session -> session.alerts().stream()).map(alert -> EngineAlerts.activeAlert(engineId, alert, true)),
                        alertsOutsideListedSessions(engineId, listed))
                .sorted(ActiveAlert.WORST_FIRST)
                .toList();
    }

    private Stream<ActiveAlert> alertsOutsideListedSessions(String engineId, Set<List<String>> listed) {
        CachedStatus cached = statuses.get(engineId);
        synchronized (cached) {
            return cached.alerts.stream()
                    .filter(alert -> alert.getComponent() != null || !listed.contains(List.of(alert.getGroup(), alert.getName())))
                    .map(alert -> EngineAlerts.activeAlert(engineId, alert, false))
                    .toList().stream();
        }
    }

    @Override
    public List<SessionProbe> getProbes(SessionRef session) {
        List<ConnectorProbes.Probe> definitions = definitions(session, session(session).status().getProbesVersion());
        return EngineAlerts.probes(definitions, call(session.getEngineId(), HttpMethod.GET,
                sessionPath(session, "probes", "states"), null, ConnectorProbes.State[].class));
    }

    /**
     * Read again only when the status reports another version: definitions change only when a probe is added or
     * removed.
     */
    private List<ConnectorProbes.Probe> definitions(SessionRef session, String probesVersion) {
        CachedStatus cached = statuses.get(session.getEngineId());
        List<String> key = List.of(session.getGroup(), session.getSessionId());
        synchronized (cached) {
            CachedProbes probes = cached.probes.get(key);
            if (probes != null && probes.version.equals(probesVersion)) {
                return probes.definitions;
            }
        }
        List<ConnectorProbes.Probe> definitions = List.of(call(session.getEngineId(), HttpMethod.GET, sessionPath(session, "probes"), null,
                ConnectorProbes.Probe[].class));
        synchronized (cached) {
            cached.probes.put(key, new CachedProbes(probesVersion, definitions));
        }
        return definitions;
    }

    @Override
    public List<SessionProbe> getComponentProbes(String engineId, String component) {
        CachedStatus cached = cached(engineId);
        synchronized (cached) {
            FreshRead<List<SessionProbe>> probes = refreshed(cached, cached.componentProbes.get(component), () -> readComponentProbes(engineId, component));
            // the component is a path variable any reader may send: names read no more must not pile up
            Instant now = clock.instant();
            cached.componentProbes.values().removeIf(read -> !now.isBefore(read.freshUntil()));
            cached.componentProbes.put(component, probes);
            return probes.get();
        }
    }

    private List<SessionProbe> readComponentProbes(String engineId, String component) {
        ConnectorProbes.State[] states = call(engineId, HttpMethod.GET, List.of("engine", component, "probes", "states"), null,
                ConnectorProbes.State[].class);
        return EngineAlerts.probes(
                List.of(call(engineId, HttpMethod.GET, List.of("engine", component, "probes"), null, ConnectorProbes.Probe[].class)),
                states);
    }

    @Override
    public void clearComponentAlert(String engineId, String component, String probe) {
        operate(engineId, HttpMethod.POST, List.of("engine", component, "probes", probe, "clear"), null);
    }

    @Override
    public Optional<HaStatus> getHa(String engineId) {
        CachedStatus cached = cached(engineId);
        synchronized (cached) {
            cached.ha = refreshed(cached, cached.ha, () -> readHa(engineId));
            return cached.ha.get();
        }
    }

    private Optional<HaStatus> readHa(String engineId) {
        // outside the try: an unknown engine is a 404 too, but not an engine without high availability
        registry.get(engineId);
        try {
            return Optional.of(call(engineId, HttpMethod.GET, List.of("ha"), null, HaStatus.class));
        } catch (GatewayException e) {
            if (e.getStatusCode().value() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    @Override
    public List<HaSession> getHaSessions(String engineId) {
        CachedStatus cached = cached(engineId);
        synchronized (cached) {
            cached.haSessions = refreshed(cached, cached.haSessions,
                    () -> List.of(call(engineId, HttpMethod.GET, List.of("ha", "sessions"), null, HaSession[].class)));
            return cached.haSessions.get();
        }
    }

    @Override
    public SwitchoverOutcome switchover(String engineId, @Nullable String successor) {
        String query = successor == null ? null : "to=" + UriUtils.encodeQueryParam(successor, StandardCharsets.UTF_8);
        try {
            return call(clientForSwitchover(engineId), engineId, HttpMethod.POST, List.of("ha", "switchover"), query,
                    null, ConnectorSwitchover.class).outcome();
        } finally {
            markStale(engineId);
        }
    }

    @Override
    public void setElectable(String engineId, boolean electable) {
        try {
            call(clientForSwitchover(engineId), engineId, HttpMethod.POST, List.of("ha", "electable"), null,
                    Map.of("electable", electable), Void.class);
        } finally {
            markStale(engineId);
        }
    }

    @Override
    public void resync(String engineId) {
        operate(engineId, HttpMethod.POST, List.of("ha", "resync"), null);
    }

    @Override
    public void resyncSession(SessionRef session) {
        operate(session.getEngineId(), HttpMethod.POST, List.of("ha", "sessions", session.getGroup(), session.getSessionId(), "resync"), null);
    }

    private CachedStatus cached(String engineId) {
        RegisteredEngine engine = registry.get(engineId);
        CachedStatus cached = statuses.computeIfAbsent(engineId, id -> new CachedStatus());
        synchronized (cached) {
            cached.followRegistration(engine);
        }
        return cached;
    }

    private <T> FreshRead<T> refreshed(CachedStatus cached, @Nullable FreshRead<T> last, Supplier<T> read) {
        Instant now = clock.instant();
        if (last != null && now.isBefore(last.freshUntil())) {
            return last;
        }
        cached.failIfUnanswered(now);
        try {
            T value = read.get();
            return new FreshRead<>(value, null, clock.instant().plus(STATUS_FRESH));
        } catch (GatewayException e) {
            Instant freshUntil = failureFreshUntil();
            cached.rememberIfUnanswered(e, freshUntil);
            return new FreshRead<>(null, e, freshUntil);
        }
    }

    private Instant failureFreshUntil() {
        return clock.instant().plus(properties.getEngineRequestTimeout());
    }

    private List<EngineSession> sessions(String engineId) {
        CachedStatus cached = cached(engineId);
        synchronized (cached) {
            Instant now = clock.instant();
            if (!cached.isFresh(now)) {
                cached.failIfUnanswered(now);
                try {
                    ConnectorStatus status = call(engineId, HttpMethod.GET, List.of("status"), null, ConnectorStatus.class);
                    if (cached.described == null || !cached.described.getVersion().equals(status.getSessionsVersion())) {
                        cached.described = call(engineId, HttpMethod.GET, List.of("sessions"), null, ConnectorSessions.class);
                    }
                    readAlertsIfChanged(engineId, cached, status);
                    cached.sessions = join(cached.described, status, cached.alerts);
                    cached.failure = null;
                    cached.freshUntil = clock.instant().plus(STATUS_FRESH);
                } catch (GatewayException e) {
                    cached.failure = e;
                    cached.freshUntil = failureFreshUntil();
                    cached.rememberIfUnanswered(e, cached.freshUntil);
                }
            }
            if (cached.failure != null) {
                throw cached.failure;
            }
            return cached.sessions;
        }
    }

    /**
     * The alerts' own version is kept rather than the status's: it is at least as recent, so a change racing the two
     * calls is not read twice.
     */
    private void readAlertsIfChanged(String engineId, CachedStatus cached, ConnectorStatus status) {
        if (cached.alertsVersion == null || cached.alertsVersion != status.getAlertsVersion()) {
            ConnectorAlerts alerts = call(engineId, HttpMethod.GET, List.of("alerts"), null, ConnectorAlerts.class);
            cached.alertsVersion = alerts.getAlertsVersion();
            cached.alerts = alerts.getAlerts();
        }
    }

    /**
     * A session that came after the description was read is left out until the next poll reads the new one.
     */
    private static List<EngineSession> join(ConnectorSessions described, ConnectorStatus status, List<ConnectorAlerts.Alert> alerts) {
        Map<List<String>, ConnectorSessions.Session> descriptions = new HashMap<>();
        described.getSessions().forEach(session -> descriptions.put(List.of(session.getGroup(), session.getName()), session));
        Map<List<String>, List<ConnectorAlerts.Alert>> alertsBySession = new HashMap<>();
        alerts.stream()
                .filter(alert -> alert.getComponent() == null)
                .forEach(alert -> alertsBySession.computeIfAbsent(List.of(alert.getGroup(), alert.getName()), key -> new ArrayList<>()).add(alert));
        List<EngineSession> joined = new ArrayList<>();
        for (ConnectorStatus.Session session : status.getSessions()) {
            List<String> key = List.of(session.getGroup(), session.getName());
            ConnectorSessions.Session description = descriptions.get(key);
            if (description != null) {
                joined.add(new EngineSession(description, session, alertsBySession.getOrDefault(key, List.of())));
            }
        }
        return joined;
    }

    /**
     * Marks the status stale after, so the next poll shows the operation's effect.
     */
    private void operate(String engineId, HttpMethod method, List<String> path, @Nullable Object body) {
        operate(client, engineId, method, path, null, body);
    }

    private void operate(RestClient engineClient, String engineId, HttpMethod method, List<String> path, @Nullable String query,
                         @Nullable Object body) {
        try {
            call(engineClient, engineId, method, path, query, body, Void.class);
        } finally {
            markStale(engineId);
        }
    }

    private void markStale(String engineId) {
        CachedStatus cached = statuses.get(engineId);
        if (cached != null) {
            synchronized (cached) {
                cached.markStale();
            }
        }
    }

    private EngineSession session(SessionRef session) {
        return sessions(session.getEngineId()).stream()
                .filter(s -> s.status().getGroup().equals(session.getGroup()) && s.status().getName().equals(session.getSessionId()))
                .findFirst()
                .orElseThrow(() -> GatewayException.unknownSession(session));
    }

    private static List<String> sessionPath(SessionRef session, String... operation) {
        List<String> path = new ArrayList<>(List.of("sessions", session.getGroup(), session.getSessionId()));
        path.addAll(List.of(operation));
        return path;
    }

    /**
     * An answer given up on before the engine's limit would report a failure for a switchover still going ahead.
     */
    private RestClient clientForSwitchover(String engineId) {
        Duration switchoverMaxDuration = getHa(engineId).map(HaStatus::getSwitchoverMaxDuration).orElse(null);
        if (switchoverMaxDuration == null) {
            return client;
        }
        return clientsByReadTimeout.computeIfAbsent(switchoverMaxDuration.plus(properties.getEngineRequestTimeout()), this::clientWaiting);
    }

    private RestClient clientWaiting(Duration readTimeout) {
        return clientBuilder.clone().requestFactory(EngineRequestFactory.create(properties, sslBundles, readTimeout)).build();
    }

    private <T> T call(String engineId, HttpMethod method, List<String> path, @Nullable Object body, Class<T> responseType) {
        return call(client, engineId, method, path, null, body, responseType);
    }

    private <T> T call(RestClient engineClient, String engineId, HttpMethod method, List<String> path, @Nullable String query,
                       @Nullable Object body, Class<T> responseType) {
        RegisteredEngine engine = registry.get(engineId);
        RestClient.RequestBodySpec request = engineClient.method(method)
                .uri(uri(engine.getBaseUrl(), path, query))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + engine.getToken());
        if (body != null) {
            request.body(body);
        }
        try {
            return request.retrieve()
                    .onStatus(HttpStatusCode::isError, (req, response) -> {
                        throw problem(engineId, response.getStatusCode(), readProblem(response.getBody().readAllBytes()));
                    })
                    .body(responseType);
        } catch (ResourceAccessException e) {
            throw GatewayException.unavailable(engineId, e);
        }
    }

    private static URI uri(URI baseUrl, List<String> path, @Nullable String query) {
        StringBuilder uri = new StringBuilder(StringUtils.trimTrailingCharacter(baseUrl.toString(), '/')).append('/').append(API_VERSION);
        path.forEach(segment -> uri.append('/').append(UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8)));
        if (query != null) {
            uri.append('?').append(query);
        }
        return URI.create(uri.toString());
    }

    private String readProblem(byte[] body) {
        try {
            ProblemDetail problem = jsonMapper.readValue(body, ProblemDetail.class);
            return problem.getDetail() != null ? problem.getDetail() : new String(body, StandardCharsets.UTF_8);
        } catch (RuntimeException notAProblem) {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private static GatewayException problem(String engineId, HttpStatusCode status, String detail) {
        return switch (status.value()) {
            case 400 -> GatewayException.invalid(detail);
            case 401 -> GatewayException.tokenRefused(engineId);
            case 404 -> GatewayException.notFound(detail);
            case 409 -> GatewayException.rejected(detail);
            default -> GatewayException.failed(engineId, status.value() + " " + detail);
        };
    }

    private static SessionSummary summary(EngineSession session) {
        ConnectorSessions.Session description = session.description();
        ConnectorStatus.Session status = session.status();
        return SessionSummary.builder()
                .group(status.getGroup())
                .id(status.getName())
                .type(SessionType.valueOf(description.getType()))
                .instanceId(description.getInstanceId())
                .configIds(description.getConfigs().stream().map(ConnectorSessions.Config::getName).toList())
                .runningConfigId(status.getSelectedConfig())
                .identity(identity(session.selectedConfig().getIdentity()))
                .status(SessionStatus.valueOf(status.getStatus()))
                .desiredState(SessionDesiredState.valueOf(status.getDesiredState()))
                .pendingSettingsUpdate(status.isPendingSettingsUpdate())
                .messagesLoggerInstanceId(description.getMessagesLoggerInstanceId())
                .monitoringInstanceId(description.getMonitoringInstanceId())
                .alertLevel(session.alerts().stream().map(alert -> AlertLevel.valueOf(alert.getLevel())).max(Comparator.naturalOrder()).orElse(null))
                .alertCount(session.alerts().size())
                .build();
    }

    private static FixIdentity identity(ConnectorSessions.Identity identity) {
        Function<ConnectorSessions.CompIds, CompIds> compIds = ids -> CompIds.builder()
                .compId(ids.getCompId())
                .subId(ids.getSubId())
                .locationId(ids.getLocationId())
                .build();
        return FixIdentity.builder()
                .fixVersion(identity.getFixVersion())
                .defaultApplVerId(identity.getDefaultApplVerId())
                .sender(compIds.apply(identity.getSender()))
                .target(compIds.apply(identity.getTarget()))
                .build();
    }

    private record EngineSession(ConnectorSessions.Session description, ConnectorStatus.Session status,
                                 List<ConnectorAlerts.Alert> alerts) {

        ConnectorSessions.Config selectedConfig() {
            return description.getConfigs().stream()
                    .filter(config -> config.getName().equals(status.getSelectedConfig()))
                    .findFirst()
                    .orElse(description.getConfigs().get(0));
        }
    }

    private record CachedProbes(String version, List<ConnectorProbes.Probe> definitions) {
    }

    private record FreshRead<T>(@Nullable T value, @Nullable GatewayException failure, Instant freshUntil) {

        T get() {
            if (failure != null) {
                throw failure;
            }
            return value;
        }
    }

    record ConnectorSwitchover(SwitchoverOutcome outcome) {
    }

    /**
     * Also holds a failed call, for as long as the request timeout: the viewers waiting on an engine that does not
     * answer do not each wait it out in turn, and a poll does not spend all its time waiting. Reads share this lock, so
     * an engine that did not answer fails all of them: each waiting in its turn would keep the lock busy. The
     * description, the alerts and each session's probes are kept until the status reports another version of them.
     */
    private static final class CachedStatus {
        @Nullable RegisteredEngine engine;
        @Nullable Instant freshUntil;
        @Nullable ConnectorSessions described;
        @Nullable List<EngineSession> sessions;
        @Nullable GatewayException failure;
        @Nullable FreshRead<Void> unanswered;
        @Nullable Long alertsVersion;
        List<ConnectorAlerts.Alert> alerts;
        final Map<List<String>, CachedProbes> probes;
        @Nullable FreshRead<Optional<HaStatus>> ha;
        @Nullable FreshRead<List<HaSession>> haSessions;
        final Map<String, FreshRead<List<SessionProbe>>> componentProbes;

        CachedStatus() {
            this.alerts = List.of();
            this.probes = new HashMap<>();
            this.componentProbes = new HashMap<>();
        }

        /**
         * An engine announcing itself again has restarted or moved: what was read from, or failed on, the previous one
         * no longer holds.
         */
        void followRegistration(RegisteredEngine current) {
            if (engine != null && !(engine.getBaseUrl().equals(current.getBaseUrl()) && engine.getToken().equals(current.getToken()))) {
                markStale();
            }
            engine = current;
        }

        void markStale() {
            freshUntil = null;
            unanswered = null;
            ha = null;
            haSessions = null;
            componentProbes.clear();
        }

        void failIfUnanswered(Instant now) {
            if (unanswered != null && now.isBefore(unanswered.freshUntil())) {
                unanswered.get();
            }
        }

        void rememberIfUnanswered(GatewayException e, Instant freshUntil) {
            if (e.isUnanswered()) {
                unanswered = new FreshRead<>(null, e, freshUntil);
            }
        }

        boolean isFresh(Instant now) {
            return freshUntil != null && now.isBefore(freshUntil);
        }
    }
}
