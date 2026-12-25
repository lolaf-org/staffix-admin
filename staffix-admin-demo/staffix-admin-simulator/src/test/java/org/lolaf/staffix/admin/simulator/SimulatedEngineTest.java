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

import org.junit.jupiter.api.Test;
import org.lolaf.staffix.api.FixDictionaryId;
import org.lolaf.staffix.api.admin.AdminApi;
import org.lolaf.staffix.api.admin.FixInitiatorTargets;
import org.lolaf.staffix.api.components.EngineComponent;
import org.lolaf.staffix.api.alerting.ProbeId;
import org.lolaf.staffix.api.alerting.ProbeScope;
import org.lolaf.staffix.api.monitoring.FixMeterDescriptor;
import org.lolaf.staffix.api.monitoring.FixSessionsMonitoringContext;
import org.lolaf.staffix.api.session.FixSession.FixSessionType;
import org.lolaf.staffix.api.session.FixSession;
import org.lolaf.staffix.api.session.FixSessionDesiredState;
import org.lolaf.staffix.api.session.FixSessionId;
import org.lolaf.staffix.api.session.FixSessionProbeScope;
import org.lolaf.staffix.api.session.FixSessionSettings;
import org.lolaf.staffix.api.session.plugins.FixSessionsPluginSettings;
import org.lolaf.staffix.api.version.FixRegularVersion;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class SimulatedEngineTest {

    private final SimulatedEngine paris = SimulationScenario.engines().getFirst();
    private final Random random = new Random(42);

    private FixSession session(String group, String name) {
        return paris.getManagedFixSessions().stream()
                .filter(s -> s.getFixSessionId().getGroup().equals(group) && s.getFixSessionId().getName().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private void ticks(int count) {
        for (int i = 0; i < count; i++) {
            paris.tick(random);
        }
    }

    @Test
    void describesASessionsMetersAsStaffixMonitoringDoesTheApplicationsTimerAndCounterIncluded() {
        FixSessionId trading = session("alpha", "trading").getFixSessionId();

        List<FixMeterDescriptor> meters = paris.getFixSessionMeters(trading);

        assertThat(meters).extracting(FixMeterDescriptor::getName)
                .contains("messages.read.latency", "messages.write.latency", "session.logon.status", SimulatedMonitoring.PRICING_TIMER);
        assertThat(meters).filteredOn(FixMeterDescriptor::isCustom)
                .extracting(FixMeterDescriptor::getName, FixMeterDescriptor::getType, FixMeterDescriptor::getTagKeys)
                .containsExactlyInAnyOrder(
                        tuple(SimulatedMonitoring.PRICING_TIMER, FixMeterDescriptor.Type.TIMER, List.of(SimulatedMonitoring.VENUE)),
                        tuple(SimulatedMonitoring.SENT_COUNTER, FixMeterDescriptor.Type.COUNTER, List.of(SimulatedMonitoring.VENUE)));
        assertThat(session("alpha", "trading").getPluginContext(FixSessionsMonitoringContext.class)).get()
                .extracting(FixSessionsMonitoringContext::getMeterDescriptors).isEqualTo(meters);
    }

    @Test
    void refusesToClearAnAlertByHandAsStaffixRefusesAPolledCondition() {
        ProbeScope trading = FixSessionProbeScope.of(session("alpha", "trading").getFixSessionId());

        assertThat(paris.clearAlert(ProbeId.of(trading, "session-down"))).isFalse();
        assertThatThrownBy(() -> paris.clearAlert(ProbeId.of(trading, "unknown"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void answersTheDictionaryOfEachSessionsApplication() {
        assertThat(paris.getManagedFixSessions()).isNotEmpty()
                .allSatisfy(session -> assertThat(session.getApplication().getDictionaryId()).isEqualTo(FixDictionaryId.of(FixRegularVersion.VERSION_44)));
    }

    @Test
    void logsSessionsOnWithinTheirWindowAndKeepsAnOperatorLogout() {
        ticks(3);
        FixSessionId acme = session("acme", "trading").getFixSessionId();
        assertThat(session("acme", "trading").isLoggedIn()).isTrue();
        assertThat(session("globex", "drop-copy").isLoggedIn()).isFalse();

        paris.logoutSession(acme);
        ticks(5);

        assertThat(session("acme", "trading").isLoggedIn()).isFalse();
        assertThat(session("acme", "trading").getDesiredState().name()).isEqualTo("LOGGED_OUT");
    }

    @Test
    void refusesWhatStaffixRefuses() {
        FixSessionId acme = session("acme", "trading").getFixSessionId();

        assertThatThrownBy(() -> paris.resetSession(acme, AdminApi.ResetFixSessionMode.LOGOUT_LOGON_RESET_NUM_FLAG))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("needs an initiator session");
        ticks(3);
        assertThatThrownBy(() -> paris.sendFixMessage(acme, "8=FIX.4.4|55=VOD.L|", '|', false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MsgType(35)");
    }

    @Test
    void switchesAnInitiatorToItsBackup() {
        FixInitiatorTargets trading = paris.getInitiatorsTargets().stream()
                .filter(targets -> targets.getInstanceId().equals("alpha-trading"))
                .findFirst()
                .orElseThrow();
        FixSessionId backup = trading.getBackupTargets().get(0).getFixSessionId();

        paris.switchInitiatorSession(backup);

        assertThat(paris.getInitiatorsTargets()).filteredOn(targets -> targets.getInstanceId().equals("alpha-trading"))
                .singleElement().extracting(FixInitiatorTargets::getActiveFixSessionId).isEqualTo(backup);
        assertThat(session("alpha", "trading-drp").getFixSessionSettings().getFixSessionId()).isEqualTo(backup);
    }

    @Test
    void servesRealStaffixComponentSettings() {
        assertThat(paris.getComponentsSettings()).extracting(settings -> settings.getClass().getSimpleName())
                .containsExactly("OtlpMessagesLoggerSettings", "OtlpMessagesLoggerSettings",
                        "OtlpMicrometerMonitoringManagerSettings", "AsyncFixSessionsPluginSettings", "FileMessageStoreSettings");
        assertThat(paris.getComponentsSettings()).filteredOn(FixSessionsPluginSettings.class::isInstance)
                .extracting(settings -> List.copyOf(((FixSessionsPluginSettings<?>) settings).getPluginTypes()).getLast().getSimpleName())
                .containsOnly("FixSessionsMonitoringManager");
    }

    @Test
    void namesTheStoreHoldingItsComponentsWhichDoNotChange() {
        assertThat(paris.getComponents()).hasSize(5).allSatisfy(component ->
                assertThat(paris.isComponentsStorePersistent(component.getComponentsStoreInstanceId())).isFalse());
        EngineComponent component = paris.getComponents().getFirst();
        assertThatThrownBy(() -> paris.removeComponent(component)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void namesTheSessionsUsingEachComponent() {
        List<FixSessionId> sessions = paris.getAcceptorsSessions().stream().flatMap(acceptor -> acceptor.getFixSessionIds().stream()).toList();
        EngineComponent store = paris.getComponents().getLast();
        assertThat(paris.getSessionsUsing(store)).containsAll(sessions).hasSize(sessions.size() + paris.getInitiatorsTargets().size());
        assertThat(paris.getComponents()).flatExtracting(paris::getSessionsUsing)
                .as("a logger and a monitoring plugin each").hasSize(3 * paris.getSessionsUsing(store).size());
    }

    private FixSessionSettings settingsOf(String group, String name) {
        return session(group, name).getFixSessionSettings();
    }

    @Test
    void anUpdateAskedToRestartRestartsTheLiveSessionOnItsNewSettings() {
        ticks(3);
        FixSessionSettings acme = settingsOf("acme", "trading");

        paris.updateFixSessionSettings(acme.getFixSessionId(), acme.toBuilder().desiredSessionState(FixSessionDesiredState.LOGGED_OUT).build(), true);

        assertThat(session("acme", "trading").isLoggedIn()).isFalse();
        assertThat(settingsOf("acme", "trading").getDesiredSessionState()).isEqualTo(FixSessionDesiredState.LOGGED_OUT);
        assertThat(session("acme", "trading").hasPendingSettingsUpdate()).isFalse();
    }

    @Test
    void aLiveSessionKeepsItsSettingsUntilItNextConnects() {
        ticks(3);
        FixSessionSettings acme = settingsOf("acme", "trading");

        paris.updateFixSessionSettings(acme.getFixSessionId(), acme.toBuilder().testingMode(true).build(), false);

        assertThat(session("acme", "trading").isLoggedIn()).isTrue();
        assertThat(session("acme", "trading").hasPendingSettingsUpdate()).isTrue();
        assertThat(settingsOf("acme", "trading").isTestingMode()).isFalse();

        paris.logoutSession(acme.getFixSessionId());
        paris.logonSession(acme.getFixSessionId());
        ticks(1);

        assertThat(session("acme", "trading").isLoggedIn()).isTrue();
        assertThat(session("acme", "trading").hasPendingSettingsUpdate()).isFalse();
        assertThat(settingsOf("acme", "trading").isTestingMode()).isTrue();
    }

    @Test
    void aDisconnectedSessionIsUpdatedAtOnceKeepingAnOperatorLogout() {
        ticks(3);
        FixSessionSettings acme = settingsOf("acme", "trading");
        paris.logoutSession(acme.getFixSessionId());

        paris.updateFixSessionSettings(acme.getFixSessionId(), acme.toBuilder().testingMode(true).build(), false);

        assertThat(session("acme", "trading").hasPendingSettingsUpdate()).isFalse();
        assertThat(settingsOf("acme", "trading").isTestingMode()).isTrue();
        assertThat(session("acme", "trading").getDesiredState()).isEqualTo(FixSessionDesiredState.LOGGED_OUT);
    }

    @Test
    void changingAnAcceptorSessionsIdNeedsTheRestart() {
        FixSessionSettings acme = settingsOf("acme", "trading");
        FixSessionSettings renamed = acme.toBuilder()
                .fixSessionId(FixSessionId.of(FixRegularVersion.VERSION_44, FixSessionId.FixSessionIdBuilder.builder()
                        .group("acme").name("renamed").senderCompID("STAFFIX-PAR").targetCompID("ACME").build()))
                .build();

        assertThatThrownBy(() -> paris.updateFixSessionSettings(acme.getFixSessionId(), renamed, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ask for the restart");
        assertThat(settingsOf("acme", "trading")).isEqualTo(acme);
    }

    @Test
    void anInitiatorRunningABackupIsUpdatedThroughItsMainConfig() {
        FixSessionSettings main = settingsOf("alpha", "trading");
        FixSessionId backup = paris.getInitiatorsTargets().stream()
                .filter(targets -> targets.getMainTarget().getFixSessionId().equals(main.getFixSessionId()))
                .findFirst().orElseThrow().getBackupTargets().getFirst().getFixSessionId();
        paris.switchInitiatorSession(backup);

        paris.updateFixSessionSettings(main.getFixSessionId(), main.toBuilder().testingMode(true).build(), true);

        assertThat(session("alpha", "trading-drp").getFixSessionSettings().isTestingMode()).isTrue();
        assertThat(paris.findFixSessionsSettingsStore(main.getFixSessionId(), FixSessionType.INITIATOR)).isPresent();
        assertThatThrownBy(() -> paris.updateFixSessionSettings(main.getFixSessionId(), settingsOf("acme", "trading")
                .toBuilder().fixSessionType(FixSessionType.INITIATOR).build(), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAcceptorSessionIsAddedAndRemoved() {
        FixSessionSettings hooli = settingsOf("acme", "trading").toBuilder()
                .fixSessionId(FixSessionId.of(FixRegularVersion.VERSION_44, FixSessionId.FixSessionIdBuilder.builder()
                        .group("hooli").name("trading").senderCompID("STAFFIX-PAR").targetCompID("HOOLI").build()))
                .build();

        paris.addFixSessionSettings("simulated", hooli);
        ticks(3);
        assertThat(session("hooli", "trading").isLoggedIn()).isTrue();
        assertThatThrownBy(() -> paris.addFixSessionSettings("simulated", hooli)).isInstanceOf(IllegalStateException.class);

        paris.removeFixSessionSettings(hooli.getFixSessionId(), FixSessionType.ACCEPTOR);
        assertThat(paris.getManagedFixSessions()).noneMatch(s -> s.getFixSessionId().equals(hooli.getFixSessionId()));
    }
}
