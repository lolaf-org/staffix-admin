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
package org.lolaf.staffix.admin.sandbox;

import lombok.extern.slf4j.Slf4j;
import org.lolaf.ringos.Deadline;
import org.lolaf.staffix.admin.http.HttpAdminApiSettings;
import org.lolaf.staffix.alerting.slf4j.Slf4jAlertsPublisherSettings;
import org.lolaf.staffix.api.FixAcceptorBuilder;
import org.lolaf.staffix.api.FixEngine;
import org.lolaf.staffix.api.FixEngineBuilder;
import org.lolaf.staffix.api.ObjectRef;
import org.lolaf.staffix.api.ObjectRegistry;
import org.lolaf.staffix.api.FixInitiatorBuilder;
import org.lolaf.staffix.api.FixInitiatorTarget;
import org.lolaf.staffix.api.alerting.FixAlertsPublisherSettings;
import org.lolaf.staffix.api.application.FixApplication;
import org.lolaf.staffix.api.components.ComponentDefinition;
import org.lolaf.staffix.api.components.ComponentSettings;
import org.lolaf.staffix.api.components.ComponentsStore;
import org.lolaf.staffix.api.components.ComponentsStoreSettings;
import org.lolaf.staffix.api.ha.HaSettings;
import org.lolaf.staffix.api.monitoring.FixMonitoringConstants;
import org.lolaf.staffix.api.monitoring.FixSessionsMonitoringManager;
import org.lolaf.staffix.api.pipeline.MessagesPipelineSettings;
import org.lolaf.staffix.api.session.FixSession.FixSessionType;
import org.lolaf.staffix.api.session.FixSessionId;
import org.lolaf.staffix.api.session.FixSessionSettings;
import org.lolaf.staffix.api.session.FixSessionSettings.HaSessionSettings;
import org.lolaf.staffix.api.session.FixSessionSettings.HaSessionSettings.ReplicationMode;
import org.lolaf.staffix.api.session.FixSessionSettings.SessionScheduleSettings;
import org.lolaf.staffix.api.session.FixSessionsSettingsStore;
import org.lolaf.staffix.api.session.FixSessionsSettingsStoreSettings;
import org.lolaf.staffix.api.stores.FixMessagesStoreSettings;
import org.lolaf.staffix.api.version.FixApplVerID;
import org.lolaf.staffix.api.version.FixRegularVersion;
import org.lolaf.staffix.application.factories.simple.SimpleApplicationFactorySettings;
import org.lolaf.staffix.monitoring.micrometer.otlp.OtlpMicrometerMonitoringManagerSettings;
import org.lolaf.staffix.stores.components.file.FileComponentsStoreSettings;
import org.lolaf.staffix.stores.components.memory.MemoryComponentsStoreSettings;
import org.lolaf.staffix.stores.loggers.otlp.OtlpMessagesLoggerSettings;
import org.lolaf.staffix.stores.messages.jdbc.JdbcMessageStoreSettings;
import org.lolaf.staffix.stores.messages.memory.MemoryMessageStoreSettings;
import org.lolaf.staffix.stores.sessions.jdbc.JdbcSessionsSettingsStoreSettings;
import org.lolaf.staffix.stores.sessions.memory.MemorySessionsSettingsStoreSettings;

import javax.sql.DataSource;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * One sandbox engine: its acceptors and initiators, exporting metrics and FIX logs over OTLP and announcing itself
 * to the console through the HTTP admin API. Its messages and its sessions' settings are kept in memory and its
 * alerts logged, unless it is given another store or alerts publisher, and so are its components, unless it is given a
 * directory for them.
 */
@Slf4j
final class SandboxEngine {

    static final String METRICS = "metrics";
    private static final String LOGGER = "otlp-logger";
    private static final String APPLICATIONS = "sandbox-applications";
    private static final ObjectRef<DataSource> MESSAGES = ObjectRef.of("messages", DataSource.class)
            .describedAs("Sandbox database, messages schema").forComponents(JdbcMessageStoreSettings.class);
    private static final ObjectRef<DataSource> SAME_MESSAGES = ObjectRef.of("messagesOtherName", DataSource.class)
            .describedAs("The same database under another name").forComponents(JdbcMessageStoreSettings.class);
    private static final ObjectRef<DataSource> SESSIONS = ObjectRef.of("sessions", DataSource.class)
            .describedAs("Sandbox database, sessions' settings").forComponents(JdbcSessionsSettingsStoreSettings.class);
    private static final Duration CONNECTION_RETRY = Duration.ofSeconds(1);
    private static final String APPLICATION_SETTING_VALUE = "sandbox";

    private final String engineId;
    private final SandboxSettings settings;
    private final Map<String, Acceptor> acceptors = new LinkedHashMap<>();
    private final List<Initiator> initiators = new ArrayList<>();
    private DataSource messagesDatabase;
    private MessagesPipelineSettings messagesPipeline;
    private FixAlertsPublisherSettings alertsPublisher = Slf4jAlertsPublisherSettings.builder().instanceId("slf4j-publisher").build();
    private DataSource acceptorsSessionsDatabase;
    private Predicate<Session> sessionsInDatabase = session -> true;
    private HaSettings highAvailability;
    private Path componentsDirectory;
    private FixEngine engine;

    record Session(FixSessionId fixSessionId, FixApplication application, boolean windowClosed,
                   ReplicationMode replicationMode, boolean resetSeqNumOnLogon) {

        static Session of(String group, String name, String sender, String target, FixApplication application) {
            return of(id(group, name, sender, target), application);
        }

        static Session fixt(String group, String name, String sender, String target, FixApplication application) {
            return of(FixSessionId.ofFIXT11(FixApplVerID.FIX50SP2, FixSessionId.FixSessionIdBuilder.builder()
                    .group(group).name(name).senderCompID(sender).targetCompID(target).build()), application);
        }

        static Session backup(String group, String name, String sender, String target) {
            return of(id(group, name, sender, target), null);
        }

        Session withWindowClosed() {
            return new Session(fixSessionId, application, true, replicationMode, resetSeqNumOnLogon);
        }

        /**
         * Resetting on logon would hide the sequence numbers a failover must carry on.
         */
        Session replicated(ReplicationMode mode) {
            return new Session(fixSessionId, application, windowClosed, mode, false);
        }

        /**
         * The counterparty of a {@link #replicated} session.
         */
        Session keepingSeqNums() {
            return new Session(fixSessionId, application, windowClosed, replicationMode, false);
        }

        private static Session of(FixSessionId id, FixApplication application) {
            return new Session(id, application, false, ReplicationMode.NONE, true);
        }

        private static FixSessionId id(String group, String name, String sender, String target) {
            return FixSessionId.of(FixRegularVersion.VERSION_44, FixSessionId.FixSessionIdBuilder.builder()
                    .group(group).name(name).senderCompID(sender).targetCompID(target).build());
        }
    }

    /**
     * A backup's session only gives its id: it runs on its main target's settings and application. Several ports are
     * endpoints of the same session, tried in turn: both nodes of a pair, only its leader listening.
     */
    record Target(Session session, List<Integer> ports) {

        Target(Session session, Integer... ports) {
            this(session, List.of(ports));
        }
    }

    private record Acceptor(int port, List<Session> sessions) {
    }

    private record Initiator(String instanceId, Target main, List<Target> backups) {
    }

    SandboxEngine(String engineId, SandboxSettings settings) {
        this.engineId = engineId;
        this.settings = settings;
    }

    SandboxEngine acceptor(String instanceId, int port, Session... sessions) {
        acceptors.put(instanceId, new Acceptor(port, List.of(sessions)));
        return this;
    }

    SandboxEngine initiator(String instanceId, Target main, Target... backups) {
        initiators.add(new Initiator(instanceId, main, List.of(backups)));
        return this;
    }

    SandboxEngine messagesIn(DataSource database) {
        messagesDatabase = database;
        return this;
    }

    SandboxEngine messagesPipeline(MessagesPipelineSettings pipeline) {
        messagesPipeline = pipeline;
        return this;
    }

    SandboxEngine alertsPublisher(FixAlertsPublisherSettings publisher) {
        alertsPublisher = publisher;
        return this;
    }

    SandboxEngine highAvailability(HaSettings ha) {
        highAvailability = ha;
        return this;
    }

    /**
     * Keeps the components in files there instead of in memory, so that a change made from the console survives a restart.
     * Those declared here are only written while the directory holds none.
     */
    SandboxEngine componentsIn(Path directory) {
        componentsDirectory = directory;
        return this;
    }

    /**
     * Keeps the acceptors' sessions in the database's {@code fix_sessions_settings} table instead of in memory, seeded
     * with the sessions declared here only while the engine has none there yet.
     */
    SandboxEngine acceptorsSessionsIn(DataSource database) {
        acceptorsSessionsDatabase = database;
        return this;
    }

    /**
     * Keeps only the matching sessions there, the others staying in memory, in a store of their own.
     */
    SandboxEngine acceptorsSessionsIn(DataSource database, Predicate<Session> sessions) {
        sessionsInDatabase = sessions;
        return acceptorsSessionsIn(database);
    }

    void start() {
        SimpleApplicationFactorySettings.SimpleApplicationFactorySettingsBuilder applications = SimpleApplicationFactorySettings.builder()
                .instanceId(APPLICATIONS);
        FixEngineBuilder.FixEngineBuilderBuilder<?, ?> builder = FixEngineBuilder.builder()
                .instanceId(engineId)
                .adminApiExporter(HttpAdminApiSettings.builder()
                        .port(settings.adminApiPort())
                        .announcement(HttpAdminApiSettings.AnnouncementSettings.builder()
                                .url(settings.consoleUrl())
                                .username(settings.consoleUsername())
                                .password(settings.consolePassword())
                                .interval(Duration.ofSeconds(10))
                                .build())
                        .build())
                .highAvailability(highAvailability);
        MemoryComponentsStoreSettings.MemoryComponentsStoreSettingsBuilder components = MemoryComponentsStoreSettings.builder()
                .instanceId("memory-store")
                .fixAlertsPublisher(alertsPublisher)
                .fixMessagesLogger(OtlpMessagesLoggerSettings.builder()
                        .instanceId(LOGGER)
                        .otlpEndpointUrl(settings.otlpUrl())
                        .resourceAttribute(FixMonitoringConstants.OTLP_SERVICE_NAME, "staffix-admin-sandbox")
                        .resourceAttribute(FixMonitoringConstants.OTLP_SERVICE_INSTANCE_ID, engineId)
                        .fixMessageFieldsDelimiter('|')
                        .build())
                .fixSessionsPlugin(OtlpMicrometerMonitoringManagerSettings.builder()
                        .instanceId(METRICS)
                        .otlpEndpointUrl(settings.otlpUrl())
                        .resourceAttribute(FixMonitoringConstants.OTLP_SERVICE_NAME, "staffix-admin-sandbox")
                        .resourceAttribute(FixMonitoringConstants.OTLP_SERVICE_INSTANCE_ID, engineId)
                        .step(Duration.ofSeconds(5))
                        .baseTimeUnit(TimeUnit.MICROSECONDS)
                        .decodingLatencyEnabled(true)
                        .encodingLatencyEnabled(true)
                        .rttLatencyEnabled(true)
                        .clockOffsetEnabled(true)
                        .build());
        components.fixMessagesStore(messagesStore());
        if (messagesDatabase != null) {
            builder.registerObject(MESSAGES, messagesDatabase);
            builder.registerObject(SAME_MESSAGES, messagesDatabase);
        }
        if (acceptorsSessionsDatabase != null) {
            builder.registerObject(SESSIONS, acceptorsSessionsDatabase);
        }
        if (messagesPipeline != null) {
            components.messagesPipeline(messagesPipeline);
        }
        SandboxObjects.register(builder);
        builder.componentsStore(componentsDirectory == null ? components.build() : inFiles(components.build()));
        Map<String, List<String>> acceptorsStores = new LinkedHashMap<>();
        acceptors.forEach((instanceId, acceptor) -> {
            List<FixSessionSettings> inDatabase = new ArrayList<>();
            List<FixSessionSettings> inMemory = new ArrayList<>();
            acceptor.sessions().forEach(session -> {
                applications.application(session.fixSessionId().getQualifiedName(), session.application());
                boolean stored = acceptorsSessionsDatabase != null && sessionsInDatabase.test(session);
                (stored ? inDatabase : inMemory).add(settings(session, FixSessionType.ACCEPTOR));
            });
            List<String> stores = new ArrayList<>();
            if (acceptorsSessionsDatabase != null) {
                builder.fixSessionsSettingsStore(seeded(JdbcSessionsSettingsStoreSettings.builder()
                        .instanceId(instanceId)
                        .dataSource(SESSIONS)
                        .build(), inDatabase));
                stores.add(instanceId);
            }
            if (!inMemory.isEmpty()) {
                String memoryStore = acceptorsSessionsDatabase == null ? instanceId : instanceId + "-memory";
                builder.fixSessionsSettingsStore(MemorySessionsSettingsStoreSettings.builder().instanceId(memoryStore).fixSessionSettings(inMemory).build());
                stores.add(memoryStore);
            }
            acceptorsStores.put(instanceId, stores);
        });
        MemorySessionsSettingsStoreSettings.MemorySessionsSettingsStoreSettingsBuilder initiatorsStore =
                MemorySessionsSettingsStoreSettings.builder().instanceId("initiators");
        initiators.forEach(initiator -> {
            Session main = initiator.main().session();
            applications.application(main.fixSessionId().getQualifiedName(), main.application());
            initiatorsStore.fixSessionSetting(settings(main, FixSessionType.INITIATOR));
        });
        builder.fixSessionsSettingsStore(initiatorsStore.build());
        builder.fixApplicationFactory(applications.build());

        engine = builder.build().instance().start();
        acceptors.forEach((instanceId, acceptor) -> engine.newAcceptor(FixAcceptorBuilder.builder()
                .instanceId(instanceId)
                .bindAddress(new InetSocketAddress("localhost", acceptor.port()))
                .targetFixSessionsSettingsStoreInstancesIds(acceptorsStores.get(instanceId))
                .build()).start());
        initiators.forEach(initiator -> {
            FixInitiatorBuilder.FixInitiatorBuilderBuilder<?, ?> fixInitiator = FixInitiatorBuilder.builder()
                    .instanceId(initiator.instanceId())
                    .connectionRetry(CONNECTION_RETRY)
                    .mainTarget(target(initiator.main()));
            initiator.backups().forEach(backup -> fixInitiator.backupTarget(target(backup)));
            engine.newInitiator(fixInitiator.build()).start();
        });
        log.info("Engine {} started", engineId);
    }

    private FixMessagesStoreSettings messagesStore() {
        return messagesDatabase == null
                ? MemoryMessageStoreSettings.builder().instanceId("memory-messages-store").build()
                : JdbcMessageStoreSettings.builder().instanceId("postgres-messages-store").dataSource(MESSAGES).build();
    }

    private ComponentsStoreSettings inFiles(MemoryComponentsStoreSettings declared) {
        FileComponentsStoreSettings files = FileComponentsStoreSettings.builder().instanceId("file-store").directory(componentsDirectory.toFile()).build();
        ObjectRegistry noObjects = ObjectRegistry.ofRefs(Map.of());
        ComponentsStore store = files.instance(noObjects);
        if (store.load().isEmpty()) {
            declared.instance(noObjects).load().forEach(component -> saveWithPlaceholders(component, store));
            log.info("Wrote the components of engine {} to {}", engineId, componentsDirectory);
        }
        return files;
    }

    /**
     * Saved twice: the store writes the document, whose addresses then become placeholders, or a later run would ignore
     * the system properties that change them.
     */
    private <S extends ComponentSettings<?>> void saveWithPlaceholders(ComponentDefinition<S> component, ComponentsStore store) {
        ComponentDefinition<S> saved = store.save(component);
        String document = settings.withPlaceholders(saved.getDocument().orElseThrow());
        store.save(ComponentDefinition.of(saved.getSettings(), document, Map.of()));
    }

    /**
     * Seeds through the store itself, so the rows are exactly what it writes, and the engine then reads them back at
     * start as it would in production.
     */
    private FixSessionsSettingsStoreSettings seeded(FixSessionsSettingsStoreSettings storeSettings,
                                                    List<FixSessionSettings> sessions) {
        FixSessionsSettingsStore store = storeSettings.instance(ObjectRegistry.ofRefs(Map.of(SESSIONS, acceptorsSessionsDatabase)));
        store.bind(engineId);
        store.start();
        try {
            if (store.getSettings().isEmpty()) {
                sessions.forEach(store::add);
                log.info("Seeded {} sessions of engine {} in the database", sessions.size(), engineId);
            }
        } finally {
            store.stop(Deadline.of(Duration.ofSeconds(1)));
        }
        return storeSettings;
    }

    void stop() {
        if (engine != null) {
            engine.stop(Deadline.of(Duration.ofSeconds(5)));
        }
    }

    private static FixInitiatorTarget target(Target target) {
        FixInitiatorTarget.FixInitiatorTargetBuilder fixTarget = FixInitiatorTarget.builder()
                .fixSessionId(target.session().fixSessionId());
        target.ports().forEach(port -> fixTarget.connectAddress(new InetSocketAddress("localhost", port)));
        return fixTarget.build();
    }

    private FixSessionSettings settings(Session session, FixSessionType type) {
        FixSessionSettings.FixSessionSettingsBuilder<?, ?> settings = FixSessionSettings.builder()
                .fixSessionId(session.fixSessionId())
                .fixSessionType(type)
                .fixMessageStoreInstanceId(messagesStore().getInstanceId())
                .fixMessageLoggerInstanceId(LOGGER)
                .fixAlertsPublisherInstanceId(alertsPublisher.getInstanceId())
                .fixApplicationFactoryInstanceId(APPLICATIONS)
                .fixApplicationInstanceId(session.fixSessionId().getQualifiedName())
                .fixSessionPluginsInstanceId(FixSessionsMonitoringManager.class, METRICS)
                .rttMeasurementSettings(FixSessionSettings.RttMeasurementSettings.builder()
                        .probeInterval(Duration.ofSeconds(2))
                        .build())
                .highAvailability(HaSessionSettings.builder()
                        .replicationMode(session.replicationMode())
                        .syncAckLatencyEnabled(true)
                        .build())
                // unset rather than false, which would refuse a reset asked from the console on the other side
                .resetSeqNumOnLogon(session.resetSeqNumOnLogon() ? Boolean.TRUE : null);
        session.application().getRequiredFixSessionSettings().forEach(setting -> settings.fixApplicationSessionSetting(setting, APPLICATION_SETTING_VALUE));
        if (messagesPipeline != null) {
            settings.fixMessagesPipelineInstanceId(messagesPipeline.getInstanceId());
        }
        if (session.windowClosed()) {
            settings.sessionScheduleSettings(openOnlyTheFirstMinuteOfToday());
        }
        return settings.build();
    }

    private static SessionScheduleSettings openOnlyTheFirstMinuteOfToday() {
        DayOfWeek today = LocalDate.now().getDayOfWeek();
        return SessionScheduleSettings.builder()
                .sessionSchedule(SessionScheduleSettings.ScheduleEntry.builder()
                        .startDay(today).startTime(LocalTime.MIDNIGHT)
                        .endDay(today).endTime(LocalTime.of(0, 1))
                        .build())
                .build();
    }
}
