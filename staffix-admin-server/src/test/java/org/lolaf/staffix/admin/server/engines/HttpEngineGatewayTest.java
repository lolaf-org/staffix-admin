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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lolaf.staffix.admin.server.AdminProperties;
import org.lolaf.staffix.admin.server.SteppingClock;
import org.lolaf.staffix.admin.server.alerts.ActiveAlert;
import org.lolaf.staffix.admin.server.alerts.AlertLevel;
import org.lolaf.staffix.admin.server.alerts.SessionProbe;
import org.lolaf.staffix.admin.server.metrics.Meter;
import org.lolaf.staffix.admin.server.dictionaries.DictionaryRef;
import org.lolaf.staffix.admin.server.onboarding.EngineAnnouncement;
import org.lolaf.staffix.admin.server.sessions.ApplicationSetting;
import org.lolaf.staffix.admin.server.sessions.ResetMode;
import org.lolaf.staffix.admin.server.sessions.SessionDesiredState;
import org.lolaf.staffix.admin.server.sessions.SessionDetail;
import org.lolaf.staffix.admin.server.sessions.SessionGroup;
import org.lolaf.staffix.admin.server.sessions.SessionStatus;
import org.lolaf.staffix.admin.server.sessions.SessionSummary;
import org.lolaf.staffix.admin.server.ha.HaRole;
import org.lolaf.staffix.admin.server.ha.HaStatus;
import org.lolaf.staffix.admin.server.ha.SwitchoverOutcome;
import org.lolaf.staffix.admin.server.sessions.SessionComponents;
import org.lolaf.staffix.admin.server.sessions.SessionSettingsStore;
import org.lolaf.staffix.admin.server.TestTls;
import org.springframework.boot.ssl.DefaultSslBundleRegistry;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslStoreBundle;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpEngineGatewayTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(2);

    private static final String SESSION_COMPONENTS = """
            {"applicationFactories":[{"instanceId":"default","applicationIds":["orders"]}],"messagesStores":["default"],
             "messagesLoggers":["otlp"],"messagesPipelines":["async","default"],"alertsPublishers":["mail"],
             "sessionsPlugins":[{"instanceId":"metrics","pluginTypes":["org.lolaf.staffix.api.monitoring.FixSessionsMonitoringManager"]}]}
            """;

    private static final String SESSIONS = """
            {"instanceId":"alpha-engine","version":"v1","sessions":[
             {"group":"beta","name":"drop-copy","type":"ACCEPTOR","instanceId":"main-acceptor",
              "configs":[{"name":"drop-copy","connectAddresses":[],
                "identity":{"fixVersion":"FIXT.1.1","defaultApplVerId":"9","sender":{"compId":"US"},"target":{"compId":"BETA","locationId":"LDN"}},
                "dictionaries":[{"id":"FIXT.1.1","hash":"aa"},{"id":"default-FIX.5.0-SP2","hash":"bb"}]}],
              "messagesLoggerInstanceId":"default","monitoringInstanceId":null},
             {"group":"alpha","name":"trading","type":"INITIATOR","instanceId":"alpha-initiator",
              "configs":[{"name":"trading","connectAddresses":["alpha.example.com:9001"],
                "identity":{"fixVersion":"FIX.4.4","sender":{"compId":"US"},"target":{"compId":"ALPHA"}},
                "dictionaries":[{"id":"default-FIX.4.4","hash":"cc"}]},
               {"name":"trading-drp","connectAddresses":["drp.example.com:9001"],
                "identity":{"fixVersion":"FIX.4.4","sender":{"compId":"US","subId":"DR"},"target":{"compId":"ALPHA"}},
                "dictionaries":[{"id":"default-FIX.4.4","hash":"cc"}]}],
              "messagesLoggerInstanceId":"otlp","monitoringInstanceId":"otlp-metrics","addedLater":true}]}
            """;
    private static final String STATUS = """
            {"instanceId":"alpha-engine","sessionsVersion":"%s","alertsVersion":%d,"sessions":[
             {"group":"beta","name":"drop-copy","selectedConfig":"drop-copy",
              "desiredState":"LOGGED_OUT","status":"LOGGED_OUT_BY_OPERATOR","incomingSeqNum":1,"outgoingSeqNum":1},
             {"group":"alpha","name":"trading","selectedConfig":"trading-drp",
              "desiredState":"LOGGED_IN","status":"LOGGED_IN","pendingSettingsUpdate":true,"incomingSeqNum":12,"outgoingSeqNum":34,"probesVersion":"%s"},
             {"group":"alpha","name":"added-since","selectedConfig":"added-since",
              "desiredState":"LOGGED_IN","status":"LOGGED_IN","incomingSeqNum":1,"outgoingSeqNum":1}]}
            """;

    private static final String ALERTS = """
            {"engineId":"alpha-engine","alertsVersion":%d,"alerts":[
             {"group":"alpha","name":"trading","selectedConfig":"trading-drp","probe":"queue","level":"WARNING",
              "message":"250 queued","since":"2026-10-10T10:00:00Z","runbookUrl":"https://wiki.example.com/queue"},
             {"group":"alpha","name":"trading","selectedConfig":"trading-drp","probe":"session-down","level":"CRITICAL",
              "message":"down","since":"2026-10-10T10:05:00Z","runbookUrl":"javascript:alert(1)"},
             {"group":"beta","name":"drop-copy","selectedConfig":"drop-copy","probe":"queue","level":"CRITICAL",
              "message":"5000 queued","since":"2026-10-10T09:00:00Z"},
             {"component":"ha","probe":"ha-followers","level":"MAJOR","message":"No follower connected",
              "since":"2026-10-10T09:30:00Z"},
             {"group":"gamma","name":"replica","selectedConfig":"replica","probe":"async-store-resource","level":"MAJOR",
              "message":"down","since":"2026-10-10T09:40:00Z"}]}
            """;
    private static final String NO_ALERTS = """
            {"engineId":"alpha-engine","alertsVersion":0,"alerts":[]}
            """;
    private static final String PROBES = """
            [{"name":"session-down","description":"Down inside session time","evaluationInterval":"PT1S",
              "runbookUrl":"https://wiki.example.com/session-down","onlyWhileActive":false},
             {"name":"order-flow","description":"Time since the last order","evaluationInterval":"PT5S","reminderInterval":"PT1M",
              "onlyWhileActive":true},
             {"name":"orders","description":"Orders received","evaluationInterval":"PT1S","onlyWhileActive":true}]
            """;
    private static final String METERS = """
            [{"group":"alpha","name":"trading","meters":[
              {"name":"messages.read.latency","type":"TIMER","description":"Read","tagKeys":["msgType"],"percentiles":true,"custom":false},
              {"name":"orders.received","type":"COUNTER","description":"NewOrderSingle received","tagKeys":[],"percentiles":false,"custom":true},
              {"name":"orders.size","type":"DISTRIBUTION_SUMMARY","description":"A type from a newer engine","tagKeys":[],"percentiles":false,"custom":true}]}]
            """;
    private static final String ENGINE_METERS = """
            [{"name":"ha.follower.lag","type":"TIMER","description":"Lag","tagKeys":["follower"],"percentiles":true,"custom":false},
             {"name":"ha.follower.ack.latency","type":"TIMER","description":"Ack","tagKeys":["follower"],"percentiles":false,"custom":false},
             {"name":"ha.batch.size","type":"DISTRIBUTION_SUMMARY","description":"A type from a newer engine","tagKeys":[],"percentiles":false,"custom":false}]
            """;
    private static final String PROBE_STATES = """
            [{"probe":"session-down","level":"CRITICAL","message":"down","since":"2026-10-10T10:05:00Z",
              "lastEvaluation":"2026-10-10T10:06:00Z"},
             {"probe":"orders","suspended":true}]
            """;

    private static final String HA = """
            {"nodeId":"1","pairName":"gateway","role":"LEADER","epoch":7,"leaderId":"1","leadershipValid":true,
             "leaderElectionType":"PrimosLeaderElection","roleSince":"2026-10-10T10:00:00Z","transferLeadershipSupported":true,
             "electableSupported":true,"electable":true,"peers":["2","3"],"syncFollowers":["2"],
             "followerConnections":[{"nodeId":"2","lane":1,"address":"/10.0.0.2:40000","connected":true,"inSync":true,
               "syncFollower":true,"snapshotInProgress":false,"unsentBytes":0,"appliedOffset":4096,"lagNanos":3250000,"catchUpNanos":1200000000,"cipher":"AES/CTR/NoPadding 256 HmacSHA256"}],
             "switchoverMaxDuration":"PT4S","monitoringInstanceId":"metrics",
             "droppedFollowers":[{"nodeId":"3","lane":1,"droppedAt":"2026-10-10T10:05:00Z","heldOffUntil":"2026-10-10T10:05:02Z"}],
             "sessionSettingsDifferences":[{"store":"files","fixSessionType":"ACCEPTOR","fixSessionId":"acme.added:VERSION_44:A->B","kind":"MISSING_HERE"}],
             "lanePositions":[{"lane":0,"epoch":7,"leadership":42,"offset":2048}]}
            """;

    private static final String HA_SESSIONS = """
            [{"group":"alpha","name":"trading","fixSessionType":"INITIATOR","replicationMode":"SYNC_RECEIVED",
              "replicationAckTimeout":"PT1S","replicationQuorum":1,"inSync":false,"notReplicatedReason":"storage shared with the leader",
              "lastSendUnacknowledged":true,"unacknowledgedSends":2,"nextIncomingSeqNum":-1,"nextOutgoingSeqNum":-1,"handedOver":false,"pendingWrites":3,"lostWrites":4,
              "unencryptedMessageTypes":["S"]}]
            """;

    private volatile String sessionsVersion = "v1";
    private volatile Duration switchoverTakes = Duration.ZERO;
    private volatile long alertsVersion;
    private volatile String probesVersion = "p1";
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    private final Map<String, Integer> statuses = new ConcurrentHashMap<>();
    private final Map<String, Duration> takes = new ConcurrentHashMap<>();
    private final Set<String> hanging = ConcurrentHashMap.newKeySet();
    private final SteppingClock clock = new SteppingClock();
    private HttpServer connector;
    /**
     * Only the engine being announced answers its probe, so a test may move it.
     */
    private volatile URI announcing;
    private EngineRegistry registry;
    private HttpEngineGateway gateway;

    @BeforeEach
    void setUp() throws Exception {
        connector = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        connector.createContext("/engines/alpha-engine/", this::serve);
        connector.start();
        registry = new EngineRegistry(properties(null), (baseUrl, token, engineId) -> baseUrl.equals(announcing), Clock.systemUTC());
        announce("alpha-token", connector.getAddress().getPort());
        gateway = gateway(null);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void serve(HttpExchange exchange) throws IOException {
        String versionedPath = exchange.getRequestURI().getRawPath().substring("/engines/alpha-engine/".length());
        if (!"Bearer alpha-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                || !versionedPath.startsWith("v1/")) {
            exchange.sendResponseHeaders(versionedPath.startsWith("v1/") ? 401 : 404, -1);
            exchange.close();
            return;
        }
        String path = versionedPath.substring("v1/".length());
        String query = exchange.getRequestURI().getRawQuery();
        String request = exchange.getRequestMethod() + " " + path + (query == null ? "" : "?" + query);
        requests.add(request);
        clock.step(takes.getOrDefault(request, Duration.ZERO));
        if (hanging.contains(request)) {
            sleep(REQUEST_TIMEOUT.plusMillis(200));
        }
        bodies.put(request, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        if (path.equals("ha/switchover") || path.equals("ha/electable")) {
            sleep(switchoverTakes);
        }
        byte[] body = switch (path) {
            case "status" -> STATUS.formatted(sessionsVersion, alertsVersion, probesVersion).getBytes(StandardCharsets.UTF_8);
            case "alerts" -> (alertsVersion == 0 ? NO_ALERTS : ALERTS.formatted(alertsVersion)).getBytes(StandardCharsets.UTF_8);
            case "sessions/alpha/trading/probes" -> PROBES.getBytes(StandardCharsets.UTF_8);
            case "sessions/alpha/trading/probes/states" -> PROBE_STATES.getBytes(StandardCharsets.UTF_8);
            case "sessions" -> SESSIONS.getBytes(StandardCharsets.UTF_8);
            case "ha" -> HA.getBytes(StandardCharsets.UTF_8);
            case "ha/sessions" -> HA_SESSIONS.getBytes(StandardCharsets.UTF_8);
            case "ha/switchover" -> "{\"outcome\":\"NO_FOLLOWER_IN_SYNC\"}".getBytes(StandardCharsets.UTF_8);
            case "engine/ha/probes" -> PROBES.getBytes(StandardCharsets.UTF_8);
            case "engine/ha/probes/states" -> PROBE_STATES.getBytes(StandardCharsets.UTF_8);
            case "sessions/meters" -> METERS.getBytes(StandardCharsets.UTF_8);
            case "engine/meters" -> ENGINE_METERS.getBytes(StandardCharsets.UTF_8);
            case "dictionaries/default-FIX.4.4" -> "<fix/>".getBytes(StandardCharsets.UTF_8);
            case "session-settings-stores" -> "[{\"instanceId\":\"main\",\"persistent\":true}]".getBytes(StandardCharsets.UTF_8);
            case "session-components" -> SESSION_COMPONENTS.getBytes(StandardCharsets.UTF_8);
            case "components" -> "{\"messagesStores\":[{\"type\":\"FileMessageStoreSettings\"}]}".getBytes(StandardCharsets.UTF_8);
            case "schemas/components" -> "[{\"type\":\"MemoryMessageStoreSettings\",\"kind\":\"messages-store\",\"summary\":\"Keeps messages in memory.\",\"described\":true}]"
                    .getBytes(StandardCharsets.UTF_8);
            case "schemas/components/MemoryMessageStoreSettings" -> "{\"type\":\"object\"}".getBytes(StandardCharsets.UTF_8);
            case "components/messages-store/my%20store" -> "{\"type\":\"MemoryMessageStoreSettings\"}".getBytes(StandardCharsets.UTF_8);
            case "components-stores/files/components/test" -> "{\"tried\":\"The directory can be written to\"}".getBytes(StandardCharsets.UTF_8);
            case "components/session-plugin/metrics/test" -> "{}".getBytes(StandardCharsets.UTF_8);
            case "schemas/session-settings" -> "{\"type\":\"object\"}".getBytes(StandardCharsets.UTF_8);
            case "sessions/alpha/trading/application-settings" ->
                    "[{\"id\":\"logon.password\",\"secret\":true}]".getBytes(StandardCharsets.UTF_8);
            default -> new byte[0];
        };
        int status = statuses.getOrDefault(request, body.length > 0 ? 200 : 204);
        if (status >= 400) {
            body = ("{\"status\":" + status + ",\"detail\":\"trading is not logged in\"}").getBytes(StandardCharsets.UTF_8);
        }
        exchange.getResponseHeaders().set("Content-Type", status >= 400 ? "application/problem+json"
                : path.startsWith("dictionaries/") ? "application/xml" : "application/json");
        exchange.sendResponseHeaders(status, status == 204 ? -1 : body.length);
        if (status != 204) {
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }

    private static AdminProperties properties(String engineSslBundle) {
        return new AdminProperties(Duration.ofSeconds(90), REQUEST_TIMEOUT, Path.of("data"), engineSslBundle, false);
    }

    private HttpEngineGateway gateway(String engineSslBundle) {
        DefaultSslBundleRegistry sslBundles = new DefaultSslBundleRegistry();
        sslBundles.registerBundle("engines", SslBundle.of(SslStoreBundle.of(null, null, TestTls.trustStore())));
        return new HttpEngineGateway(registry, properties(engineSslBundle), sslBundles, RestClient.builder(),
                JsonMapper.builder().build(), clock);
    }

    @AfterEach
    void tearDown() {
        connector.stop(0);
    }

    private void announce(String token, int port) {
        announce(token, URI.create("http://127.0.0.1:" + port + "/engines/alpha-engine"));
    }

    private void announce(String token, URI baseUrl) {
        announcing = baseUrl;
        registry.announce(EngineAnnouncement.builder()
                .engineId("alpha-engine")
                .baseUrl(baseUrl)
                .token(token)
                .build());
    }

    private static SessionRef trading() {
        return SessionRef.of("alpha-engine", "alpha", "trading");
    }

    @Test
    void groupsAreSortedAndEachSessionIsNamedAfterItsMainConfig() {
        List<SessionGroup> groups = gateway.listGroups("alpha-engine");

        assertThat(groups).extracting(SessionGroup::getGroup).containsExactly("alpha", "beta");
        SessionSummary trading = groups.get(0).getSessions().get(0);
        assertThat(trading.getId()).isEqualTo("trading");
        assertThat(trading.getConfigIds()).containsExactly("trading", "trading-drp");
        assertThat(trading.getRunningConfigId()).isEqualTo("trading-drp");
        assertThat(trading.getStatus()).isEqualTo(SessionStatus.LOGGED_IN);
        assertThat(trading.isPendingSettingsUpdate()).isTrue();
        assertThat(trading.getIdentity().getSender().getSubId()).isEqualTo("DR");
        assertThat(trading.getIdentity().getDefaultApplVerId()).isNull();
        SessionSummary dropCopy = groups.get(1).getSessions().get(0);
        assertThat(dropCopy.getStatus()).isEqualTo(SessionStatus.LOGGED_OUT_BY_OPERATOR);
        assertThat(dropCopy.getDesiredState()).isEqualTo(SessionDesiredState.LOGGED_OUT);
        assertThat(dropCopy.isPendingSettingsUpdate()).isFalse();
        assertThat(dropCopy.getIdentity().getTarget().getLocationId()).isEqualTo("LDN");
    }

    @Test
    void eachSessionCarriesItsEmitters() {
        List<SessionGroup> groups = gateway.listGroups("alpha-engine");

        SessionSummary trading = groups.get(0).getSessions().get(0);
        assertThat(trading.getMessagesLoggerInstanceId()).isEqualTo("otlp");
        assertThat(trading.getMonitoringInstanceId()).isEqualTo("otlp-metrics");
        SessionSummary dropCopy = groups.get(1).getSessions().get(0);
        assertThat(dropCopy.getMessagesLoggerInstanceId()).isEqualTo("default");
        assertThat(dropCopy.getMonitoringInstanceId()).isNull();
    }

    @Test
    void aSessionDetailListsItsConfigsWithTheirAddresses() {
        SessionDetail detail = gateway.getSession(trading());

        assertThat(detail.getIncomingSeqNum()).isEqualTo(12);
        assertThat(detail.getConfigs()).extracting(config -> config.getId() + " " + config.getConnectAddresses())
                .containsExactly("trading [alpha.example.com:9001]", "trading-drp [drp.example.com:9001]");
    }

    @Test
    void operationsAddressTheSessionByItsName() {
        gateway.logon(trading());
        gateway.reset(trading(), ResetMode.RESET_SEQUENCE);
        gateway.setSeqNums(trading(), null, 42L);
        gateway.sendMessages(trading(), List.of("35=B|", "35=B|148=again|"), '|', true);
        gateway.activate(trading(), "trading");

        assertThat(requests).filteredOn(request -> !request.startsWith("GET ")).containsExactly(
                "POST sessions/alpha/trading/logon",
                "POST sessions/alpha/trading/reset",
                "PUT sessions/alpha/trading/seqnums",
                "POST sessions/alpha/trading/messages",
                "POST sessions/alpha/trading/activate");
        assertThat(bodies.get("POST sessions/alpha/trading/activate")).isEqualTo("{\"config\":\"trading\"}");
        assertThat(bodies.get("POST sessions/alpha/trading/reset")).isEqualTo("{\"mode\":\"RESET_SEQUENCE\"}");
        assertThat(bodies.get("PUT sessions/alpha/trading/seqnums")).isEqualTo("{\"outgoing\":42}");
        assertThat(bodies.get("POST sessions/alpha/trading/messages"))
                .contains("\"messages\":[\"35=B|\",\"35=B|148=again|\"]", "\"separator\":\"|\"", "\"possDup\":true");
    }

    @Test
    void aPairNodeReadsItsStatusAndSessions() {
        HaStatus ha = gateway.getHa("alpha-engine").orElseThrow();
        assertThat(ha.getMonitoringInstanceId()).isEqualTo("metrics");

        assertThat(ha.getPairName()).isEqualTo("gateway");
        assertThat(ha.getRole()).isEqualTo(HaRole.LEADER);
        assertThat(ha.getRoleSince()).isEqualTo(Instant.parse("2026-10-10T10:00:00Z"));
        assertThat(ha.getPeers()).containsExactly("2", "3");
        assertThat(ha.getSyncFollowers()).containsExactly("2");
        assertThat(ha.getFollowerConnections()).singleElement().satisfies(follower -> {
            assertThat(follower.getLane()).isEqualTo(1);
            assertThat(follower.isSyncFollower()).isTrue();
            assertThat(follower.getAppliedOffset()).isEqualTo(4096);
            assertThat(follower.getLagNanos()).isEqualTo(3_250_000);
            assertThat(follower.getCipher()).isEqualTo("AES/CTR/NoPadding 256 HmacSHA256");
        });
        assertThat(ha.getDroppedFollowers()).singleElement()
                .satisfies(dropped -> assertThat(dropped.getHeldOffUntil()).isEqualTo(Instant.parse("2026-10-10T10:05:02Z")));
        assertThat(ha.getSessionSettingsDifferences()).singleElement().satisfies(difference -> {
            assertThat(difference.getFixSessionId()).isEqualTo("acme.added:VERSION_44:A->B");
            assertThat(difference.getKind()).isEqualTo(HaStatus.SessionSettingsDifference.Kind.MISSING_HERE);
        });
        assertThat(ha.getLanePositions()).singleElement().satisfies(position -> {
            assertThat(position.getLeadership()).isEqualTo(42);
            assertThat(position.getOffset()).isEqualTo(2048);
        });
        assertThat(gateway.getHaSessions("alpha-engine")).singleElement().satisfies(session -> {
            assertThat(session.getReplicationMode()).isEqualTo("SYNC_RECEIVED");
            assertThat(session.getReplicationAckTimeout()).isEqualTo(Duration.ofSeconds(1));
            assertThat(session.getReplicationQuorum()).isEqualTo(1);
            assertThat(session.getNotReplicatedReason()).isEqualTo("storage shared with the leader");
            assertThat(session.getPendingWrites()).isEqualTo(3);
            assertThat(session.getLostWrites()).isEqualTo(4);
            assertThat(session.getUnencryptedMessageTypes()).containsExactly("S");
        });
    }

    @Test
    void aSwitchoverMayTakeWhatTheEngineAllowsItBeyondTheRequestTimeout() {
        switchoverTakes = Duration.ofMillis(2500);

        assertThat(gateway.switchover("alpha-engine", null)).isEqualTo(SwitchoverOutcome.NO_FOLLOWER_IN_SYNC);
    }

    @Test
    void aLeaderMadeUnelectableMayTakeAsLongAsASwitchover() {
        switchoverTakes = Duration.ofMillis(2500);

        gateway.setElectable("alpha-engine", false);

        assertThat(requests).contains("POST ha/electable");
    }

    @Test
    void anEngineAnsweringNotFoundHasNoHighAvailability() {
        statuses.put("GET ha", 404);

        assertThat(gateway.getHa("alpha-engine")).isEmpty();
    }

    @Test
    void anUnknownEngineIsNotAnEngineWithoutHighAvailability() {
        assertThatThrownBy(() -> gateway.getHa("no-such-engine")).isInstanceOf(GatewayException.class);
    }

    @Test
    void anUnreachableHighAvailabilityIsAFailureNotAnAbsence() {
        statuses.put("GET ha", 500);

        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
    }

    @Test
    void highAvailabilityReadsShareOneCallWithinTheFreshnessWindowAndAnActionEndsIt() {
        gateway.getHa("alpha-engine");
        gateway.getHa("alpha-engine");
        gateway.getHaSessions("alpha-engine");
        gateway.getHaSessions("alpha-engine");
        assertThat(requests).containsExactly("GET ha", "GET ha/sessions");

        gateway.resync("alpha-engine");
        gateway.getHa("alpha-engine");
        assertThat(requests).containsExactly("GET ha", "GET ha/sessions", "POST ha/resync", "GET ha");

        clock.step(HttpEngineGateway.STATUS_FRESH);
        gateway.getHa("alpha-engine");
        assertThat(requests).endsWith("GET ha", "GET ha");
    }

    @Test
    void viewersQueuedBehindAHighAvailabilityReadThatTimedOutShareItsFailure() {
        failsAfterTheRequestTimeout("GET ha");

        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);

        assertThat(requests).containsExactly("GET ha");
    }

    @Test
    void viewersQueuedBehindAHighAvailabilitySessionsReadThatTimedOutShareItsFailure() {
        failsAfterTheRequestTimeout("GET ha/sessions");

        assertThatThrownBy(() -> gateway.getHaSessions("alpha-engine")).isInstanceOf(GatewayException.class);
        assertThatThrownBy(() -> gateway.getHaSessions("alpha-engine")).isInstanceOf(GatewayException.class);

        assertThat(requests).containsExactly("GET ha/sessions");
    }

    @Test
    void viewersQueuedBehindAComponentProbesReadThatTimedOutShareItsFailure() {
        failsAfterTheRequestTimeout("GET engine/ha/probes/states");

        assertThatThrownBy(() -> gateway.getComponentProbes("alpha-engine", "ha")).isInstanceOf(GatewayException.class);
        assertThatThrownBy(() -> gateway.getComponentProbes("alpha-engine", "ha")).isInstanceOf(GatewayException.class);

        assertThat(requests).containsExactly("GET engine/ha/probes/states");
    }

    @Test
    void viewersQueuedBehindAStatusReadThatTimedOutShareItsFailure() {
        failsAfterTheRequestTimeout("GET status");

        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).isInstanceOf(GatewayException.class);
        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).isInstanceOf(GatewayException.class);

        assertThat(requests).containsExactly("GET status");
    }

    @Test
    void aFailedHighAvailabilityReadOutlastsTheFreshnessWindowSoTheNextPollDoesNotWaitAgain() {
        failsAfterTheRequestTimeout("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);

        clock.step(HttpEngineGateway.STATUS_FRESH);

        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        assertThat(requests).containsExactly("GET ha");
    }

    @Test
    void aFailedStatusReadOutlastsTheFreshnessWindowSoTheNextPollDoesNotWaitAgain() {
        failsAfterTheRequestTimeout("GET status");
        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).isInstanceOf(GatewayException.class);

        clock.step(HttpEngineGateway.STATUS_FRESH);

        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).isInstanceOf(GatewayException.class);
        assertThat(requests).containsExactly("GET status");
    }

    @Test
    void aHighAvailabilityReadIsTriedAgainARequestTimeoutAfterItFailed() {
        failsAfterTheRequestTimeout("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        statuses.clear();
        takes.clear();

        clock.step(REQUEST_TIMEOUT);

        assertThat(gateway.getHa("alpha-engine")).isPresent();
    }

    @Test
    void aStatusReadIsTriedAgainARequestTimeoutAfterItFailed() {
        failsAfterTheRequestTimeout("GET status");
        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).isInstanceOf(GatewayException.class);
        statuses.clear();
        takes.clear();

        clock.step(REQUEST_TIMEOUT);

        assertThat(gateway.listGroups("alpha-engine")).isNotEmpty();
    }

    @Test
    void anActionForgetsAFailure() {
        failsAfterTheRequestTimeout("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        statuses.clear();
        takes.clear();

        gateway.resync("alpha-engine");

        assertThat(gateway.getHa("alpha-engine")).isPresent();
    }

    @Test
    void aSlowAnswerStaysFreshForTheWholeWindow() {
        takes.put("GET ha", REQUEST_TIMEOUT);
        takes.put("GET status", REQUEST_TIMEOUT);

        gateway.getHa("alpha-engine");
        gateway.getHa("alpha-engine");
        gateway.listGroups("alpha-engine");
        gateway.listGroups("alpha-engine");

        assertThat(requests).containsExactly("GET ha", "GET status", "GET sessions", "GET alerts");
    }

    @Test
    void anEngineThatDoesNotAnswerAHighAvailabilityReadFailsItsOtherReadsAtOnce() {
        hangs("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);

        assertThatThrownBy(() -> gateway.getHaSessions("alpha-engine")).hasMessageContaining("did not answer");
        assertThatThrownBy(() -> gateway.getComponentProbes("alpha-engine", "ha")).hasMessageContaining("did not answer");
        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).hasMessageContaining("did not answer");

        assertThat(requests).containsExactly("GET ha");
    }

    @Test
    void anEngineThatDoesNotAnswerAStatusReadFailsItsOtherReadsAtOnce() {
        hangs("GET status");
        assertThatThrownBy(() -> gateway.listGroups("alpha-engine")).isInstanceOf(GatewayException.class);

        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).hasMessageContaining("did not answer");

        assertThat(requests).containsExactly("GET status");
    }

    @Test
    void aFailureTheEngineAnsweredLeavesItsOtherReadsAlone() {
        failsAfterTheRequestTimeout("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);

        assertThat(gateway.listGroups("alpha-engine")).isNotEmpty();
    }

    @Test
    void allReadsAreTriedAgainARequestTimeoutAfterTheEngineDidNotAnswer() {
        hangs("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        hanging.clear();
        takes.clear();

        clock.step(REQUEST_TIMEOUT);

        assertThat(gateway.listGroups("alpha-engine")).isNotEmpty();
    }

    @Test
    void anActionForgetsThatTheEngineDidNotAnswer() {
        hangs("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        hanging.clear();
        takes.clear();

        gateway.resync("alpha-engine");

        assertThat(gateway.listGroups("alpha-engine")).isNotEmpty();
    }

    @Test
    void aReannouncedEngineIsCalledAgainRatherThanTakenForOneThatDidNotAnswer() {
        hangs("GET ha");
        assertThatThrownBy(() -> gateway.getHa("alpha-engine")).isInstanceOf(GatewayException.class);
        hanging.clear();
        takes.clear();

        announce("restarted-token", connector.getAddress().getPort());

        assertThatThrownBy(() -> gateway.getHa("alpha-engine"))
                .isInstanceOfSatisfying(GatewayException.class, e -> assertThat(e.getBody().getDetail()).contains("refused its token"));
    }

    private void hangs(String request) {
        hanging.add(request);
        takes.put(request, REQUEST_TIMEOUT);
    }

    private void failsAfterTheRequestTimeout(String request) {
        statuses.put(request, 500);
        takes.put(request, REQUEST_TIMEOUT);
    }

    @Test
    void highAvailabilityActionsAddressTheEngineAndTheSession() {
        assertThat(gateway.switchover("alpha-engine", null)).isEqualTo(SwitchoverOutcome.NO_FOLLOWER_IN_SYNC);
        gateway.setElectable("alpha-engine", false);
        gateway.resyncSession(trading());

        assertThat(requests).containsExactly("GET ha", "POST ha/switchover", "GET ha", "POST ha/electable", "POST ha/sessions/alpha/trading/resync");
        assertThat(bodies.get("POST ha/electable")).isEqualTo("{\"electable\":false}");
    }

    @Test
    void aComponentsProbesCarryTheirStatesAndItsAlertClears() {
        assertThat(gateway.getComponentProbes("alpha-engine", "ha")).isNotEmpty();
        gateway.getComponentProbes("alpha-engine", "ha");
        assertThat(requests).containsExactly("GET engine/ha/probes/states", "GET engine/ha/probes");

        gateway.clearComponentAlert("alpha-engine", "ha", "ha-followers");
        assertThat(requests).contains("POST engine/ha/probes/ha-followers/clear");
    }

    @Test
    void readsWithinTheFreshnessWindowShareOneStatusCall() {
        gateway.listGroups("alpha-engine");
        gateway.getSession(trading());
        gateway.getDictionaries(trading());
        assertThat(requests).containsExactly("GET status", "GET sessions", "GET alerts");

        clock.step(HttpEngineGateway.STATUS_FRESH);
        gateway.listGroups("alpha-engine");
        assertThat(requests).as("same sessions version").containsExactly("GET status", "GET sessions", "GET alerts", "GET status");
    }

    @Test
    void anotherSessionsVersionReadsTheSessionsAgain() {
        gateway.listGroups("alpha-engine");

        sessionsVersion = "v2";
        clock.step(HttpEngineGateway.STATUS_FRESH);
        gateway.listGroups("alpha-engine");

        assertThat(requests).containsExactly("GET status", "GET sessions", "GET alerts", "GET status", "GET sessions");
    }

    @Test
    void anEngineWithNoOngoingAlertShowsNone() {
        SessionSummary trading = gateway.listGroups("alpha-engine").get(0).getSessions().get(0);

        assertThat(trading.getAlertLevel()).isNull();
        assertThat(trading.getAlertCount()).isZero();
        assertThat(gateway.listAlerts("alpha-engine")).isEmpty();
    }

    @Test
    void alertsAreReadOnlyWhenTheirVersionMovesAndEachSessionCarriesItsOwn() {
        alertsVersion = 5L;
        SessionSummary trading = gateway.listGroups("alpha-engine").get(0).getSessions().get(0);

        assertThat(trading.getAlertLevel()).isEqualTo(AlertLevel.CRITICAL);
        assertThat(trading.getAlertCount()).isEqualTo(2);
        clock.step(HttpEngineGateway.STATUS_FRESH);
        gateway.listGroups("alpha-engine");
        assertThat(requests).as("same alerts version").containsExactly("GET status", "GET sessions", "GET alerts", "GET status");

        alertsVersion = 6L;
        clock.step(HttpEngineGateway.STATUS_FRESH);
        gateway.listGroups("alpha-engine");
        assertThat(requests).endsWith("GET status", "GET alerts");
    }

    @Test
    void anEnginesAlertsAreTheWorstFirstThenTheOldestNamedAfterTheSessionOrTheComponent() {
        alertsVersion = 5L;

        assertThat(gateway.listAlerts("alpha-engine"))
                .extracting(alert -> (alert.getComponent() != null ? alert.getComponent()
                        : alert.getGroup() + "." + alert.getSessionId() + "/" + alert.getConfigId()) + " " + alert.getProbe() + " "
                        + alert.getLevel())
                .containsExactly("beta.drop-copy/drop-copy queue CRITICAL", "alpha.trading/trading-drp session-down CRITICAL",
                        "ha ha-followers MAJOR", "gamma.replica/replica async-store-resource MAJOR",
                        "alpha.trading/trading-drp queue WARNING");
    }

    @Test
    void anAlertOfASessionTheEngineDoesNotRunIsKeptAndSaysSo() {
        alertsVersion = 5L;

        assertThat(gateway.listAlerts("alpha-engine")).filteredOn(alert -> alert.getComponent() == null)
                .extracting(ActiveAlert::getSessionId, ActiveAlert::isSessionListed)
                .containsExactly(tuple("drop-copy", true), tuple("trading", true), tuple("replica", false), tuple("trading", true));
    }

    @Test
    void onlyAWebRunbookLinkIsKept() {
        alertsVersion = 5L;

        assertThat(gateway.listAlerts("alpha-engine")).extracting(ActiveAlert::getProbe, ActiveAlert::getRunbookUrl)
                .containsExactly(tuple("queue", null), tuple("session-down", null), tuple("ha-followers", null),
                        tuple("async-store-resource", null), tuple("queue", URI.create("https://wiki.example.com/queue")));
    }

    @Test
    void anApplicationCounterIsListedAndAMeterOfAnUnknownTypeIsLeftOut() {
        assertThat(gateway.getMeters("alpha-engine")).singleElement().satisfies(session -> assertThat(session.getMeters())
                .extracting(Meter::getName, Meter::getType, Meter::isCustom)
                .containsExactly(tuple("messages.read.latency", Meter.Type.TIMER, false), tuple("orders.received", Meter.Type.COUNTER, true)));
    }

    @Test
    void anEngineMeterSaysWhetherItHasPercentilesAndAMeterOfAnUnknownTypeIsLeftOut() {
        assertThat(gateway.getEngineMeters("alpha-engine")).extracting(Meter::getName, Meter::isPercentiles)
                .containsExactly(tuple("ha.follower.lag", true), tuple("ha.follower.ack.latency", false));
    }

    @Test
    void aProbeSaysWhetherItRunsOnlyWhileLoggedInAndWhetherItIsSuspended() {
        List<SessionProbe> probes = gateway.getProbes(trading());

        assertThat(probes).extracting(SessionProbe::getName, SessionProbe::isOnlyWhileLoggedIn, SessionProbe::isSuspended)
                .containsExactly(tuple("session-down", false, false), tuple("order-flow", true, false), tuple("orders", true, true));
        assertThat(probes.get(2).getLastEvaluation()).as("suspended before its first evaluation").isNull();
    }

    @Test
    void probeDefinitionsAreReadOnlyWhenTheirVersionMovesAndStatesOnEveryCall() {
        gateway.getProbes(trading());
        List<SessionProbe> probes = gateway.getProbes(trading());

        assertThat(requests).containsExactly("GET status", "GET sessions", "GET alerts", "GET sessions/alpha/trading/probes",
                "GET sessions/alpha/trading/probes/states", "GET sessions/alpha/trading/probes/states");
        assertThat(probes).extracting(SessionProbe::getName).containsExactly("session-down", "order-flow", "orders");
        assertThat(probes.get(0).getLevel()).isEqualTo(AlertLevel.CRITICAL);
        assertThat(probes.get(0).getSince()).isEqualTo(Instant.parse("2026-10-10T10:05:00Z"));
        assertThat(probes.get(0).getEvaluationInterval()).isEqualTo(Duration.ofSeconds(1));
        assertThat(probes.get(1).getLevel()).as("not evaluated yet").isNull();
        assertThat(probes.get(1).getLastEvaluation()).isNull();
        assertThat(probes.get(1).getReminderInterval()).isEqualTo(Duration.ofMinutes(1));
        assertThat(probes).extracting(SessionProbe::getRunbookUrl)
                .containsExactly(URI.create("https://wiki.example.com/session-down"), null, null);

        probesVersion = "p2";
        clock.step(HttpEngineGateway.STATUS_FRESH);
        gateway.getProbes(trading());
        assertThat(requests).filteredOn(request -> request.endsWith("/probes")).hasSize(2);
    }

    @Test
    void aSessionNotYetDescribedIsLeftOutUntilItIs() {
        assertThat(gateway.listGroups("alpha-engine").get(0).getSessions()).extracting(SessionSummary::getId)
                .containsExactly("trading");
    }

    @Test
    void anOperationReadsAFreshStatusAndTheNextPollSeesItsEffect() {
        gateway.listGroups("alpha-engine");

        gateway.logon(trading());
        gateway.listGroups("alpha-engine");

        assertThat(requests).containsExactly("GET status", "GET sessions", "GET alerts", "POST sessions/alpha/trading/logon", "GET status");
    }

    @Test
    void aReannouncedEngineIsReadAgainWithinTheWindow() {
        gateway.listGroups("alpha-engine");

        announce("restarted-token", connector.getAddress().getPort());

        assertThatThrownBy(() -> gateway.listGroups("alpha-engine"))
                .isInstanceOfSatisfying(GatewayException.class, e -> assertThat(e.getBody().getDetail()).contains("refused its token"));
    }

    @Test
    void anEngineRefusalKeepsItsStatusAndReason() {
        statuses.put("POST sessions/alpha/trading/messages", 409);

        assertThatThrownBy(() -> gateway.sendMessages(trading(), List.of("35=B|"), '|', false))
                .isInstanceOfSatisfying(GatewayException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getBody().getDetail()).isEqualTo("trading is not logged in");
                });
    }

    @Test
    void unknownSessionsConfigsAndTokensAreReported() throws Exception {
        statuses.put("POST sessions/gamma/trading/logon", 404);
        statuses.put("POST sessions/alpha/trading/activate", 404);

        assertThatThrownBy(() -> gateway.logon(SessionRef.of("alpha-engine", "gamma", "trading")))
                .isInstanceOfSatisfying(GatewayException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> gateway.activate(trading(), "trading-uat"))
                .isInstanceOfSatisfying(GatewayException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        announce("stale-token", connector.getAddress().getPort());
        assertThatThrownBy(() -> gateway.listGroups("alpha-engine"))
                .isInstanceOfSatisfying(GatewayException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getBody().getDetail()).contains("refused its token");
                });
    }

    @Test
    void anEngineThatDoesNotAnswerIsUnavailable() throws Exception {
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }
        announce("alpha-token", closedPort);

        assertThatThrownBy(() -> gateway.listGroups("alpha-engine"))
                .isInstanceOfSatisfying(GatewayException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void anHttpsEngineIsCalledWithTheConfiguredBundlesTrust() throws Exception {
        URI httpsBaseUrl = startHttpsConnector();
        announce("alpha-token", httpsBaseUrl);

        assertThat(gateway("engines").listGroups("alpha-engine")).extracting(SessionGroup::getGroup).contains("alpha");
    }

    @Test
    void anHttpsEngineNotTrustedIsUnavailable() throws Exception {
        URI httpsBaseUrl = startHttpsConnector();
        announce("alpha-token", httpsBaseUrl);

        assertThatThrownBy(() -> gateway.listGroups("alpha-engine"))
                .isInstanceOfSatisfying(GatewayException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    private URI startHttpsConnector() throws IOException {
        connector.stop(0);
        HttpsServer httpsConnector = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        httpsConnector.setHttpsConfigurator(new HttpsConfigurator(TestTls.serverContext()));
        httpsConnector.createContext("/engines/alpha-engine/", this::serve);
        httpsConnector.start();
        connector = httpsConnector;
        return URI.create("https://127.0.0.1:" + connector.getAddress().getPort() + "/engines/alpha-engine");
    }

    @Test
    void eachConfigDecodesWithItsOwnDictionaries() {
        assertThat(gateway.getDictionaries(SessionRef.of("alpha-engine", "alpha", "trading")))
                .containsExactly(DictionaryRef.of("default-FIX.4.4", "cc"));
        assertThat(gateway.getDictionaries(SessionRef.of("alpha-engine", "beta", "drop-copy")))
                .extracting(DictionaryRef::getId).containsExactly("FIXT.1.1", "default-FIX.5.0-SP2");
        assertThat(gateway.getDictionaryXml("alpha-engine", "default-FIX.4.4")).isEqualTo("<fix/>".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void sessionSettingsAreReplacedRemovedAndAddedThroughTheirRoutes() {
        JsonMapper json = JsonMapper.builder().build();
        JsonNode settings = json.readTree("{\"fixSessionType\":\"ACCEPTOR\"}");

        gateway.updateSessionSettings(trading(), settings, false);
        gateway.updateSessionSettings(trading(), settings, true);
        gateway.removeSession(trading());
        gateway.addSession("alpha-engine", "main", settings);

        assertThat(requests).contains("PUT sessions/alpha/trading/settings?restart=false",
                "PUT sessions/alpha/trading/settings?restart=true", "DELETE sessions/alpha/trading/settings",
                "POST session-settings-stores/main/sessions");
        assertThat(bodies.get("POST session-settings-stores/main/sessions")).isEqualTo("{\"fixSessionType\":\"ACCEPTOR\"}");
    }

    @Test
    void componentsAreReadReplacedRemovedAndAddedThroughTheirRoutes() {
        JsonNode document = JsonMapper.shared().readTree("{\"type\":\"MemoryMessageStoreSettings\"}");
        ComponentRef store = ComponentRef.of("alpha-engine", "messages-store", "my store", null);
        ComponentRef plugin = ComponentRef.of("alpha-engine", "session-plugin", "metrics", "Async&Settings");

        assertThat(gateway.listComponentTypes("alpha-engine")).containsExactly(ComponentType.builder()
                .type("MemoryMessageStoreSettings").kind("messages-store").summary("Keeps messages in memory.").described(true).build());
        assertThat(gateway.getComponentSchema("alpha-engine", "MemoryMessageStoreSettings").path("type").asString()).isEqualTo("object");
        assertThat(gateway.getComponent(store)).isEqualTo(document);
        gateway.replaceComponent(store, document, false, true);
        gateway.replaceComponent(plugin, document, true, false);
        gateway.removeComponent(plugin);
        gateway.addComponent("alpha-engine", "files", document);

        assertThat(requests).contains("PUT components/messages-store/my%20store?restart=false&acceptMessagesLoss=true",
                "PUT components/session-plugin/metrics?restart=true&acceptMessagesLoss=false&type=Async%26Settings",
                "DELETE components/session-plugin/metrics?type=Async%26Settings");
        assertThat(bodies.get("POST components-stores/files/components")).isEqualTo(document.toString());
    }

    @Test
    void componentsAreTriedThroughTheirRoutes() {
        JsonNode document = JsonMapper.shared().readTree("{\"type\":\"MemoryMessageStoreSettings\"}");

        assertThat(gateway.testNewComponent("alpha-engine", "files", document).getTried()).isEqualTo("The directory can be written to");
        assertThat(gateway.testReplacement(ComponentRef.of("alpha-engine", "session-plugin", "metrics", "Async&Settings"), document).getTried()).isNull();

        assertThat(requests).contains("POST components/session-plugin/metrics/test?type=Async%26Settings");
        assertThat(bodies.get("POST components-stores/files/components/test")).isEqualTo(document.toString());
        assertThat(bodies.get("POST components/session-plugin/metrics/test?type=Async%26Settings")).isEqualTo(document.toString());
    }

    @Test
    void aComponentChangeMayTakeLongerThanTheRequestTimeout() {
        hanging.add("DELETE components/messages-store/slow");

        gateway.removeComponent(ComponentRef.of("alpha-engine", "messages-store", "slow", null));

        assertThat(requests).contains("DELETE components/messages-store/slow");
    }

    @Test
    void aSessionChangeWaitingForAComponentsMayTakeLongerThanTheRequestTimeout() {
        JsonNode settings = JsonMapper.shared().readTree("{}");
        SessionRef slow = SessionRef.of("alpha-engine", "alpha", "slow");
        List<String> changes = List.of("PUT sessions/alpha/slow/settings", "DELETE sessions/alpha/slow/settings",
                "POST session-settings-stores/slow/sessions", "POST sessions/alpha/slow/activate");
        hanging.addAll(changes);

        gateway.updateSessionSettings(slow, settings, false);
        gateway.removeSession(slow);
        gateway.addSession("alpha-engine", "slow", settings);
        gateway.activate(slow, "backup");

        assertThat(requests.stream().map(request -> request.replaceFirst("\\?.*", ""))).containsAll(changes);
    }

    @Test
    void storesSchemaAndApplicationSettingsAreRead() {
        assertThat(gateway.listSessionSettingsStores("alpha-engine"))
                .containsExactly(SessionSettingsStore.builder().instanceId("main").persistent(true).build());
        assertThat(gateway.getSessionSettingsSchema("alpha-engine").path("type").asString()).isEqualTo("object");
        assertThat(gateway.getComponents("alpha-engine").at("/messagesStores/0/type").asString()).isEqualTo("FileMessageStoreSettings");
        assertThat(gateway.getSessionComponents("alpha-engine")).isEqualTo(SessionComponents.builder()
                .applicationFactory(SessionComponents.ApplicationFactory.builder().instanceId("default").applicationId("orders").build())
                .messagesStore("default")
                .messagesLogger("otlp")
                .messagesPipeline("async")
                .messagesPipeline("default")
                .alertsPublisher("mail")
                .sessionsPlugin(SessionComponents.SessionsPlugin.builder()
                        .instanceId("metrics").pluginType("org.lolaf.staffix.api.monitoring.FixSessionsMonitoringManager").build())
                .build());
        assertThat(gateway.getApplicationSettings(trading()))
                .containsExactly(ApplicationSetting.builder().id("logon.password").secret(true).build());
    }
}
