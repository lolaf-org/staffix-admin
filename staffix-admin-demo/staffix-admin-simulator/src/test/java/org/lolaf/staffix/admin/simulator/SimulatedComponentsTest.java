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
package org.lolaf.staffix.admin.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lolaf.ringos.Deadline;
import org.lolaf.staffix.admin.http.HttpAdminApiSettings;
import org.lolaf.staffix.api.admin.AdminApiExporter;
import org.lolaf.staffix.api.monitoring.FixSessionsMonitoringManager;
import org.lolaf.staffix.api.session.FixSession;
import org.lolaf.staffix.api.session.FixSessionSettings;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Changes a simulated engine's components as the console does, through staffix's HTTP admin API.
 */
class SimulatedComponentsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TOKEN = "token";
    private static final String STORE = "components/messages-store/default";

    private final HttpClient client = HttpClient.newHttpClient();
    private SimulatedEngine paris;
    private AdminApiExporter exporter;
    private int port;

    @BeforeEach
    void serveAnEngineWhoseSessionsAreLoggedIn() throws IOException {
        paris = SimulationScenario.engines().getFirst();
        Random random = new Random(1);
        for (int i = 0; i < 3; i++) {
            paris.tick(random);
        }
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        exporter = HttpAdminApiSettings.builder().bindAddress("127.0.0.1").port(port).apiToken(TOKEN).build().instance();
        exporter.export(paris);
    }

    @AfterEach
    void stop() {
        exporter.shutdown(Deadline.of(Duration.ofSeconds(1)));
    }

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/engines/paris-prod/v1/" + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + TOKEN)
                .method(method, HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode read(String path) throws Exception {
        HttpResponse<String> response = call("GET", path, "");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private void change(int expectedStatus, String method, String path, String body) throws Exception {
        HttpResponse<String> response = call(method, path, body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
    }

    private void add(int expectedStatus, String document) throws Exception {
        change(expectedStatus, "POST", "components-stores/simulated/components", document);
    }

    private FixSession acme() {
        return paris.getManagedFixSessions().stream()
                .filter(session -> session.getFixSessionId().getQualifiedName().equals("acme.trading")).findFirst().orElseThrow();
    }

    @Test
    void offersComponentsOfSeveralKindsWithTheObjectsTheyCanName() throws Exception {
        assertThat(read("schemas/components")).extracting(type -> type.path("type").asText()).contains("FileMessageStoreSettings",
                "MemoryMessageStoreSettings", "FileMessagesLoggerSettings", "Slf4jMessagesLoggerSettings", "OtlpMessagesLoggerSettings",
                "Slf4jAlertsPublisherSettings", "AsyncFixSessionsPluginSettings", "ThrottlingFixSessionsPluginSettings");
        assertThat(read("schemas/components/FileMessagesLoggerSettings").at("/properties/messageFilter/x-staffix-objects")).hasToString(
                "[{\"name\":\"allButHeartbeatsLogged\",\"description\":\"Leaves heartbeats out\"},{\"name\":\"allMessagesLogged\"}]");
        assertThat(read("schemas/components/OtlpMessagesLoggerSettings").at("/properties/messageFilter/x-staffix-objects"))
                .extracting(object -> object.path("name").asText())
                .containsExactly("allButHeartbeatsLogged", "allMessagesLogged", "applicationMessagesLogged");
    }

    @Test
    void anAddedStoreCanBeNamedByASessionWhichThenKeepsItFromBeingRemoved() throws Exception {
        add(201, "{\"schemaVersion\":1,\"type\":\"MemoryMessageStoreSettings\",\"instanceId\":\"memory\"}");
        add(409, "{\"schemaVersion\":1,\"type\":\"MemoryMessageStoreSettings\",\"instanceId\":\"memory\"}");
        assertThat(read("session-components").path("messagesStores")).extracting(JsonNode::asText).containsExactly("default", "memory");

        FixSessionSettings settings = acme().getFixSessionSettings();
        paris.updateFixSessionSettings(settings.getFixSessionId(), settings.toBuilder().fixMessageStoreInstanceId("memory").build(), false);

        assertThat(read("components").at("/messagesStores/1/usedBy/0/group").asText()).isEqualTo("acme");
        change(409, "DELETE", "components/messages-store/memory", "");

        paris.updateFixSessionSettings(settings.getFixSessionId(), settings, true);
        change(204, "DELETE", "components/messages-store/memory", "");
        change(409, "DELETE", STORE, "");
    }

    @Test
    void aReplacedLoggerIsTakenUpAtTheNextConnectionOrAtOnceWithARestart() throws Exception {
        String logger = "components/messages-logger/clients-otlp";
        String document = ((ObjectNode) read(logger)).put("messageFilter", "allButHeartbeatsLogged").toString();

        change(204, "PUT", logger + "?restart=false", document);
        assertThat(acme().isLoggedIn()).isTrue();
        assertThat(acme().hasPendingSettingsUpdate()).isTrue();
        assertThat(read(logger).path("messageFilter").asText()).isEqualTo("allButHeartbeatsLogged");

        change(204, "PUT", logger + "?restart=true", document);
        assertThat(acme().isLoggedIn()).isFalse();
        assertThat(acme().hasPendingSettingsUpdate()).isFalse();
    }

    @Test
    void aStoreInAnotherDirectoryNeedsTheLossOfMessagesAccepted() throws Exception {
        String moved = ((ObjectNode) read(STORE)).put("storageDirectoryPath", "elsewhere").toString();

        change(409, "PUT", STORE + "?restart=false", moved);
        change(204, "PUT", STORE + "?restart=false&acceptMessagesLoss=true", moved);

        assertThat(read(STORE).path("storageDirectoryPath").asText()).isEqualTo("elsewhere");
    }

    @Test
    void aTestChecksTheSettingsAndChangesNothing() throws Exception {
        String components = call("GET", "components", "").body();
        String memory = "{\"schemaVersion\":1,\"type\":\"MemoryMessageStoreSettings\",\"instanceId\":\"memory\"}";
        String moved = ((ObjectNode) read(STORE)).put("storageDirectoryPath", "elsewhere").toString();

        HttpResponse<String> tested = call("POST", "components-stores/simulated/components/test", memory);
        assertThat(tested.statusCode()).as(tested.body()).isEqualTo(200);
        assertThat(JSON.readTree(tested.body()).has("tried")).isFalse();
        change(200, "POST", STORE + "/test", moved);
        change(400, "POST", STORE + "/test", ((ObjectNode) read(STORE)).put("messageFilter", "unknown").toString());

        assertThat(call("GET", "components", "").body()).isEqualTo(components);
    }

    @Test
    void settingsStaffixRefusesAreRefused() throws Exception {
        ObjectNode logger = (ObjectNode) read("components/messages-logger/clients-otlp");

        change(400, "PUT", "components/messages-logger/clients-otlp?restart=false", logger.put("messageFilter", "unknown").toString());
        add(409, "{\"schemaVersion\":1,\"type\":\"Slf4jAlertsPublisherSettings\",\"instanceId\":\"mail\"}");
        add(201, "{\"schemaVersion\":1,\"type\":\"Slf4jAlertsPublisherSettings\"}");
    }

    @Test
    void theMetersFollowAReplacedMonitoringPlugin() throws Exception {
        String plugin = "components/session-plugin/clients-metrics";
        ObjectNode document = (ObjectNode) read(plugin);
        assertThat(meters()).noneMatch(name -> name.contains("decod"));

        ((ObjectNode) document.path("delegateSettings")).put("decodingLatencyEnabled", true);
        change(204, "PUT", plugin + "?restart=true", document.toString());

        assertThat(meters()).anyMatch(name -> name.contains("decod"));
    }

    @Test
    void aThrottledMonitoringPluginHasMeters() throws Exception {
        add(201, "{\"schemaVersion\":1,\"type\":\"ThrottlingFixSessionsPluginSettings\",\"maxReceivedMessages\":10,\"delegateSettings\":"
                + "{\"type\":\"OtlpMicrometerMonitoringManagerSettings\",\"instanceId\":\"throttled\",\"otlpEndpointUrl\":\"http://otel:4318\"}}");

        FixSessionSettings settings = acme().getFixSessionSettings();
        paris.updateFixSessionSettings(settings.getFixSessionId(),
                settings.toBuilder().clearFixSessionPluginsInstanceIds()
                        .fixSessionPluginsInstanceId(FixSessionsMonitoringManager.class, "throttled").build(), true);

        assertThat(meters()).isNotEmpty();
    }

    @Test
    void aRefusedValueReadFromAPlaceholderIsNamedByItsPlaceholder() throws Exception {
        System.setProperty("simulated.filter", "resolved-value");
        try {
            String document = ((ObjectNode) read("components/messages-logger/clients-otlp"))
                    .put("messageFilter", "${sysprop:simulated.filter}").toString();

            HttpResponse<String> refused = call("PUT", "components/messages-logger/clients-otlp?restart=false", document);

            assertThat(refused.statusCode()).isEqualTo(400);
            assertThat(refused.body()).contains("${sysprop:simulated.filter}").doesNotContain("resolved-value");
        } finally {
            System.clearProperty("simulated.filter");
        }
    }

    private Iterable<String> meters() {
        return paris.getFixSessionMeters(acme().getFixSessionId()).stream().map(meter -> meter.getName()).toList();
    }
}
