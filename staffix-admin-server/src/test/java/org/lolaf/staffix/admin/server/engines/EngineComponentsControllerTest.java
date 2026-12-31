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
import org.lolaf.staffix.admin.audit.AuditOutcome;
import org.lolaf.staffix.admin.audit.AuditSink;
import org.lolaf.staffix.admin.server.audit.AuditLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("mock")
@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(roles = "READER")
class EngineComponentsControllerTest {

    private static final String ENGINE = "/api/engines/london-prod";
    private static final String STORE = ENGINE + "/components/messages-store/orders";
    private static final ComponentRef STORE_REF = ComponentRef.of("london-prod", "messages-store", "orders", null);
    private static final JsonNode STORED = JsonMapper.shared().readTree(
            "{\"type\":\"JdbcMessageStoreSettings\",\"instanceId\":\"orders\",\"tablePrefix\":\"fix_\"}");
    private static final JsonNode CHANGED = JsonMapper.shared().readTree(
            "{\"type\":\"JdbcMessageStoreSettings\",\"instanceId\":\"orders\",\"tablePrefix\":\"other_\"}");

    @Autowired
    private MockMvc mockMvc;
    @MockitoSpyBean
    private EngineGateway gateway;
    @MockitoSpyBean
    private AuditSink auditSink;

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

        assertThat(new EngineComponentsController(gateway, mock(AuditLog.class)).getComponents("alpha")).hasToString(
                "{\"messagesLoggers\":[{\"type\":\"Async\",\"wrapped\":{\"otlpEndpointUrl\":\"${env:COLLECTOR}\"}}]}");
    }

    @Test
    void aReaderSeesTheTypesTheirSchemasAndAComponentsDocument() throws Exception {
        doReturn(STORED).when(gateway).getComponent(STORE_REF);

        mockMvc.perform(get(ENGINE + "/schemas/components")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("MemoryMessageStoreSettings"))
                .andExpect(jsonPath("$[0].kind").value("messages-store"));
        mockMvc.perform(get(ENGINE + "/schemas/components/MemoryMessageStoreSettings")).andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("object"));
        mockMvc.perform(get(STORE)).andExpect(status().isOk()).andExpect(jsonPath("$.tablePrefix").value("fix_"));
    }

    @Test
    void aReaderChangesNothing() throws Exception {
        mockMvc.perform(put(STORE).with(csrf()).param("restart", "false").contentType(MediaType.APPLICATION_JSON).content(CHANGED.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(STORE).with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(post(ENGINE + "/components-stores/files/components").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(CHANGED.toString())).andExpect(status().isForbidden());
        test(STORE).andExpect(status().isForbidden());
        test(ENGINE + "/components-stores/files/components").andExpect(status().isForbidden());

        verify(gateway, never()).testReplacement(any(), any());
        verify(gateway, never()).testNewComponent(any(), any(), any());
        verify(gateway, never()).replaceComponent(any(), any(), anyBoolean(), anyBoolean());
        verify(gateway, never()).removeComponent(any());
        verify(gateway, never()).addComponent(any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void aReplacementIsAuditedByTheNamesOfTheSettingsItChanges() throws Exception {
        doReturn(STORED).when(gateway).getComponent(STORE_REF);
        doNothing().when(gateway).replaceComponent(any(), any(), anyBoolean(), anyBoolean());

        replace("restart", "false").andExpect(status().isNoContent());
        replace("restart", "true", "acceptMessagesLoss", "true").andExpect(status().isNoContent());
        replace().andExpect(status().isBadRequest());

        verify(gateway).replaceComponent(STORE_REF, CHANGED, false, false);
        verify(gateway).replaceComponent(STORE_REF, CHANGED, true, true);
        verifyAudited("replace messages-store 'orders': changed tablePrefix", AuditOutcome.OK);
        verifyAudited("replace messages-store 'orders' and restart its sessions, accepting the loss of messages: changed tablePrefix",
                AuditOutcome.OK);
    }

    private ResultActions replace(String... parameters) throws Exception {
        MockHttpServletRequestBuilder request = put(STORE).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(CHANGED.toString());
        for (int i = 0; i < parameters.length; i += 2) {
            request.param(parameters[i], parameters[i + 1]);
        }
        return mockMvc.perform(request);
    }

    private void verifyAudited(String operation, AuditOutcome outcome) {
        verify(auditSink).record(argThat(entry -> entry.getOperation().equals(operation)
                && "london-prod".equals(entry.getEngineId()) && outcome.equals(entry.getOutcome())));
    }

    private ResultActions test(String tested) throws Exception {
        return mockMvc.perform(post(tested + "/test").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(CHANGED.toString()));
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void aTestTellsWhatWorksAndIsAuditedByTheNamesOfTheSettings() throws Exception {
        doReturn(STORED).when(gateway).getComponent(STORE_REF);
        doReturn(ComponentTestResult.builder().tried("The database answers").build()).when(gateway).testReplacement(STORE_REF, CHANGED);
        doReturn(ComponentTestResult.builder().build()).when(gateway).testNewComponent("london-prod", "files", CHANGED);

        test(STORE).andExpect(status().isOk()).andExpect(jsonPath("$.tried").value("The database answers"));
        test(ENGINE + "/components-stores/files/components").andExpect(status().isOk()).andExpect(jsonPath("$.tried").isEmpty());

        verify(gateway, never()).replaceComponent(any(), any(), anyBoolean(), anyBoolean());
        verify(gateway, never()).addComponent(any(), any(), any());
        verifyAudited("test messages-store 'orders': changed tablePrefix", AuditOutcome.OK);
        verifyAudited("test JdbcMessageStoreSettings 'orders' for components store files", AuditOutcome.OK);
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void aFailedTestTellsWhyAndIsAudited() throws Exception {
        doReturn(STORED).when(gateway).getComponent(STORE_REF);
        doThrow(GatewayException.rejected("no such table")).when(gateway).testReplacement(any(), any());

        test(STORE).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("no such table"));

        verifyAudited("test messages-store 'orders': changed tablePrefix", AuditOutcome.FAILED);
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void aRefusedChangeIsAuditedToo() throws Exception {
        doReturn(STORED).when(gateway).getComponent(STORE_REF);
        doThrow(GatewayException.rejected("would lose messages")).when(gateway).replaceComponent(any(), any(), anyBoolean(), anyBoolean());

        replace("restart", "false").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("would lose messages"));

        verifyAudited("replace messages-store 'orders': changed tablePrefix", AuditOutcome.FAILED);
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void aReplacementOfAComponentThatCannotBeReadIsAuditedToo() throws Exception {
        doThrow(GatewayException.notFound("no such store")).when(gateway).getComponent(STORE_REF);

        replace("restart", "true").andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("no such store"));

        verify(gateway, never()).replaceComponent(any(), any(), anyBoolean(), anyBoolean());
        verifyAudited("replace messages-store 'orders' and restart its sessions", AuditOutcome.FAILED);
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void anAddedWrapperIsAuditedUnderTheIdOfTheComponentItHolds() throws Exception {
        doNothing().when(gateway).addComponent(any(), any(), any());

        add("""
                {"type":"Async","delegateSettings":{"type":"Throttling","delegateSettings":{"type":"Micrometer","instanceId":"metrics"}}}""");
        add("""
                {"type":"Async","delegateSettings":{"type":"Micrometer"}}""");
        add("""
                {"type":"Demux","demuxedLoggers":[{"type":"Slf4j","instanceId":"console"}]}""");

        verifyAudited("add Async 'metrics' to components store files", AuditOutcome.OK);
        verifyAudited("add Async 'default' to components store files", AuditOutcome.OK);
        verifyAudited("add Demux 'default' to components store files", AuditOutcome.OK);
    }

    private void add(String document) throws Exception {
        mockMvc.perform(post(ENGINE + "/components-stores/files/components").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(document))
                .andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(roles = "WRITER")
    void componentsAreAddedAndRemovedAndAudited() throws Exception {
        ComponentRef plugin = ComponentRef.of("london-prod", "session-plugin", "metrics", "AsyncFixSessionsPluginSettings");
        doNothing().when(gateway).addComponent(any(), any(), any());
        doNothing().when(gateway).removeComponent(any());

        add(CHANGED.toString());
        mockMvc.perform(delete(ENGINE + "/components/session-plugin/metrics").param("type", "AsyncFixSessionsPluginSettings").with(csrf()))
                .andExpect(status().isNoContent());

        verify(gateway).addComponent("london-prod", "files", CHANGED);
        verify(gateway).removeComponent(plugin);
        verifyAudited("add JdbcMessageStoreSettings 'orders' to components store files", AuditOutcome.OK);
        verifyAudited("remove session-plugin 'metrics' of type AsyncFixSessionsPluginSettings", AuditOutcome.OK);
    }

    @Test
    void aComponentNamedProbesIsAComponent() throws Exception {
        doReturn(STORED).when(gateway).getComponent(ComponentRef.of("london-prod", "messages-store", "probes", null));

        mockMvc.perform(get(ENGINE + "/components/messages-store/probes")).andExpect(jsonPath("$.instanceId").value("orders"));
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
