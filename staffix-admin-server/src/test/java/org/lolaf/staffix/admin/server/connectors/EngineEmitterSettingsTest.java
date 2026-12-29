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
package org.lolaf.staffix.admin.server.connectors;

import org.junit.jupiter.api.Test;
import org.lolaf.staffix.admin.server.engines.EngineGateway;
import org.lolaf.staffix.admin.server.engines.GatewayException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EngineEmitterSettingsTest {

    private static final String EMITTERS = """
            {"messagesLoggers":[
              {"type":"OtlpMessagesLoggerSettings","instanceId":"otlp","otlpEndpointUrl":"http://collector:4318","logIncoming":true},
              {"type":"ThrottlingMessagesLoggerSettings","instanceId":"clients",
               "wrappedLoggerSettings":{"type":"OtlpMessagesLoggerSettings","instanceId":"default","otlpEndpointUrl":"http://clients:4318"}},
              {"type":"FileMessagesLoggerSettings","instanceId":"audit","logDirectory":"/var/log/fix"},
              {"type":"DemuxMessagesLoggerSettings","instanceId":"fanout"}],
             "sessionsPlugins":[
              {"type":"ThrottlingFixSessionsPluginSettings","instanceId":"metrics","pluginTypes":["ThrottlingFixSessionsPlugin"]},
              {"type":"AsyncFixSessionsPluginSettings","instanceId":"metrics","queueSize":1024,
               "delegateSettings":{"type":"OtlpMicrometerMonitoringManagerSettings","instanceId":"metrics","baseTimeUnit":"MICROSECONDS","step":"PT5S",
                 "otlpEndpointUrl":"http://collector:4318","readLatencyEnabled":true,"writeLatencyEnabled":false,
                 "decodingLatencyEnabled":true,"encodingLatencyEnabled":false,"rttLatencyEnabled":false,"clockOffsetEnabled":false},
               "pluginTypes":["AsyncFixSessionsPlugin","FixSessionsMonitoringManager"]},
              {"type":"OtlpMicrometerMonitoringManagerSettings","instanceId":"placeholders","baseTimeUnit":"${env:UNIT}","step":"${env:STEP}",
               "otlpEndpointUrl":"${env:COLLECTOR}","pluginTypes":["FixSessionsMonitoringManager"],
               "resolvedTelemetry":{"otlpEndpointUrl":"http://collector:4318","baseTimeUnit":"MICROSECONDS","step":"PT5S"}},
              {"type":"CustomMonitoringSettings","instanceId":"custom","pluginTypes":["FixSessionsMonitoringManager"]}]}
            """;

    private final EngineGateway gateway = mock(EngineGateway.class);
    private final EngineEmitterSettings settings = new EngineEmitterSettings(gateway, Clock.fixed(Instant.parse("2026-10-03T08:00:00Z"), ZoneOffset.UTC));

    EngineEmitterSettingsTest() {
        when(gateway.getComponents("alpha")).thenReturn(JsonMapper.builder().build().readTree(EMITTERS));
        when(gateway.getComponents("beta")).thenThrow(GatewayException.unknownEngine("beta"));
    }

    @Test
    void describesALoggerWithWhatItWrapsAndWhereItSends() {
        assertThat(settings.logger("alpha", "otlp")).contains(
                new EngineEmitterSettings.Logger(List.of("OtlpMessagesLoggerSettings"), "http://collector:4318", true));
        assertThat(settings.logger("alpha", "clients")).contains(new EngineEmitterSettings.Logger(
                List.of("ThrottlingMessagesLoggerSettings", "OtlpMessagesLoggerSettings"), "http://clients:4318", true));
    }

    @Test
    void tellsALoggerThatExportsNothingFromOneItCannotSeeInto() {
        assertThat(settings.logger("alpha", "audit")).get().extracting(EngineEmitterSettings.Logger::exports).isEqualTo(false);
        assertThat(settings.logger("alpha", "fanout")).get().extracting(EngineEmitterSettings.Logger::exports).isEqualTo(true);
    }

    @Test
    void findsTheMonitoringPluginBehindItsWrapperAmongPluginsSharingItsId() {
        EngineEmitterSettings.Monitor monitor = settings.monitor("alpha", "metrics").orElseThrow();

        assertThat(monitor.types()).containsExactly("AsyncFixSessionsPluginSettings", "OtlpMicrometerMonitoringManagerSettings");
        assertThat(monitor.timerBaseUnit()).isEqualTo(TimeUnit.MICROSECONDS);
        assertThat(monitor.otlpEndpoint()).isEqualTo("http://collector:4318");
        assertThat(monitor.exportStep()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void readsWhatPlaceholdersResolveTo() {
        assertThat(settings.monitor("alpha", "placeholders")).contains(new EngineEmitterSettings.Monitor(
                List.of("OtlpMicrometerMonitoringManagerSettings"), "http://collector:4318", TimeUnit.MICROSECONDS, Duration.ofSeconds(5)));
    }

    @Test
    void knowsNothingMoreOfAMonitoringPluginThatDoesNotSay() {
        EngineEmitterSettings.Monitor monitor = settings.monitor("alpha", "custom").orElseThrow();

        assertThat(monitor.timerBaseUnit()).isNull();
        assertThat(monitor.exportStep()).isNull();
    }

    @Test
    void knowsNothingOfAnEngineThatNeverAnswered() {
        assertThat(settings.logger("beta", "otlp")).isEmpty();
        assertThat(settings.monitor("alpha", "absent")).isEmpty();
    }
}
