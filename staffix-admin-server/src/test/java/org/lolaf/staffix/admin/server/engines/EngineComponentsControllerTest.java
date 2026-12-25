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

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("mock")
@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(roles = "READER")
class EngineComponentsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aReaderSeesTheEnginesComponentsAsTheEngineDescribesThem() throws Exception {
        mockMvc.perform(get("/api/engines/london-prod/components"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messagesLoggers[0].type").isNotEmpty())
                .andExpect(jsonPath("$.messagesLoggers[0].instanceId").isNotEmpty())
                .andExpect(jsonPath("$.sessionsPlugins").isNotEmpty());
    }

    @Test
    void whatATelemetryPlaceholderResolvesToStaysOnTheServer() {
        EngineGateway gateway = mock(EngineGateway.class);
        when(gateway.getComponents("alpha")).thenReturn(JsonMapper.shared().readTree("""
                {"messagesLoggers":[{"type":"Async","wrapped":{"otlpEndpointUrl":"${env:COLLECTOR}",
                 "resolvedTelemetry":{"otlpEndpointUrl":"http://collector:4318"}}}]}
                """));

        assertThat(new EngineComponentsController(gateway).getComponents("alpha")).hasToString(
                "{\"messagesLoggers\":[{\"type\":\"Async\",\"wrapped\":{\"otlpEndpointUrl\":\"${env:COLLECTOR}\"}}]}");
    }

    @Test
    void anUnknownEngineIsNotFound() throws Exception {
        mockMvc.perform(get("/api/engines/nowhere/components")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void needsALogin() throws Exception {
        mockMvc.perform(get("/api/engines/london-prod/components")).andExpect(status().isUnauthorized());
    }
}
