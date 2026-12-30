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

import lombok.Value;
import org.lolaf.staffix.api.ObjectRegistry;
import org.lolaf.staffix.api.alerting.FixAlertsPublisherSettings;
import org.lolaf.staffix.api.components.ComponentDefinition;
import org.lolaf.staffix.api.components.ComponentSettings;
import org.lolaf.staffix.api.components.StoredComponentDefinition;
import org.lolaf.staffix.api.logging.FixMessagesLoggerSettings;
import org.lolaf.staffix.api.session.FixSessionSettings;
import org.lolaf.staffix.api.session.plugins.FixSessionsPluginSettings;
import org.lolaf.staffix.api.stores.FixMessagesStoreSettings;
import org.lolaf.staffix.components.document.ComponentDocuments;
import org.lolaf.staffix.settings.constraints.SettingsConstraints;
import org.lolaf.staffix.stores.messages.file.FileMessageStoreSettings;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The components of a simulated engine, in one store that forgets changes at restart. They follow staffix's rules for a
 * change but only their settings exist: none is created, so none can fail to start.
 */
final class SimulatedComponents {

    static final String STORE = "simulated";

    private final ObjectRegistry objects;
    private final List<StoredComponentDefinition> components;

    SimulatedComponents(List<? extends ComponentSettings<?>> settings, ObjectRegistry objects) {
        this.objects = objects;
        this.components = new CopyOnWriteArrayList<>(settings.stream().map(each -> SimulatedComponent.of(ComponentDefinition.of(each))).toList());
    }

    List<StoredComponentDefinition> all() {
        return List.copyOf(components);
    }

    <S> Stream<S> settingsOf(Class<S> kind) {
        return components.stream().map(StoredComponentDefinition::getSettings).filter(kind::isInstance).map(kind::cast);
    }

    static boolean chooses(FixSessionSettings session, ComponentSettings<?> component) {
        return choices(session, component).stream().anyMatch(choice -> choice.test(component));
    }

    void add(ComponentDefinition added, Collection<FixSessionSettings> sessions) {
        requireValid(added);
        if (find(added).isPresent()) {
            throw new IllegalStateException("The engine already has " + describe(added));
        }
        if (isFirstOfItsKind(added)) {
            List<String> namingAnother = names(sessions.stream()
                    .filter(session -> !choices(session, added.getSettings()).stream().allMatch(choice -> choice.test(added.getSettings()))));
            if (!namingAnother.isEmpty()) {
                throw new IllegalStateException(describe(added) + " would be the engine's first " + kindOf(added)
                        + ", and these name another one, ignored until now: " + namingAnother);
            }
        }
        components.add(SimulatedComponent.of(added));
    }

    /**
     * @param standby whether the engine follows, the sessions' messages then going to the current store from the leader
     */
    void replace(ComponentDefinition replacement, boolean acceptMessagesLoss, boolean standby, Collection<FixSessionSettings> sessions) {
        requireValid(replacement);
        StoredComponentDefinition current = require(replacement);
        List<String> users = namesOfThoseChoosing(current, sessions);
        boolean mayLoseMessages = current.getSettings() instanceof FixMessagesStoreSettings && !users.isEmpty()
                && !isSameStorage(current.getSettings(), replacement.getSettings());
        if (mayLoseMessages && standby) {
            throw new IllegalStateException("Cannot replace " + describe(current) + " by one that does not store in a place known to be the"
                    + " same while this node follows: the leader's messages would still go to the old one, and a failover would run these"
                    + " sessions without them: " + users);
        }
        if (mayLoseMessages && !acceptMessagesLoss) {
            throw new IllegalStateException("Replacing " + describe(current) + " may lose the stored messages and sequence numbers of its"
                    + " sessions, as the new one does not store in the same place: " + users);
        }
        components.set(components.indexOf(current), SimulatedComponent.of(replacement));
    }

    /**
     * @param sessions as their store has them
     * @param running  as they run, which differs while a change is pending
     */
    void remove(ComponentDefinition removed, Collection<FixSessionSettings> sessions, Collection<FixSessionSettings> running) {
        StoredComponentDefinition current = require(removed);
        List<String> users = namesOfThoseChoosing(current, sessions);
        if (!users.isEmpty()) {
            throw new IllegalStateException("Cannot remove " + describe(current) + ", which these name: " + users);
        }
        if (current.getSettings() instanceof FixMessagesStoreSettings && settingsOf(FixMessagesStoreSettings.class).count() == 1) {
            throw new IllegalStateException("Cannot remove " + describe(current) + ": the engine does not start without a " + kindOf(current));
        }
        List<String> stillOnIt = namesOfThoseChoosing(current, running);
        if (!stillOnIt.isEmpty()) {
            throw new IllegalStateException("Cannot remove " + describe(current) + ", which these sessions still run on, although their"
                    + " settings no longer name it: " + stillOnIt);
        }
        components.remove(current);
    }

    private static List<Predicate<ComponentSettings<?>>> choices(FixSessionSettings session, ComponentSettings<?> ofTheKindOf) {
        return switch (ofTheKindOf) {
            case FixMessagesStoreSettings store -> List.of(named(session.getFixMessageStoreInstanceId()));
            case FixMessagesLoggerSettings logger -> List.of(named(session.getFixMessageLoggerInstanceId()));
            case FixAlertsPublisherSettings publisher -> List.of(named(session.getFixAlertsPublisherInstanceId()));
            case FixSessionsPluginSettings<?> plugin -> session.getFixSessionPluginsInstanceIds().entrySet().stream()
                    .map(chosen -> named(chosen.getValue()).and(component -> component instanceof FixSessionsPluginSettings<?> candidate
                            && candidate.getPluginTypes().contains(chosen.getKey())))
                    .toList();
            default -> List.of();
        };
    }

    private static Predicate<ComponentSettings<?>> named(String instanceId) {
        return component -> component.getInstanceId().equals(instanceId);
    }

    private static boolean isSameStorage(ComponentSettings<?> current, ComponentSettings<?> replacement) {
        return current instanceof FileMessageStoreSettings files && replacement instanceof FileMessageStoreSettings others
                && files.getStorageDirectoryPath().equals(others.getStorageDirectoryPath());
    }

    private boolean isFirstOfItsKind(ComponentDefinition added) {
        return components.stream().noneMatch(component -> kindOf(component).equals(kindOf(added)));
    }

    private void requireValid(ComponentDefinition definition) {
        ComponentSettings<?> settings = definition.getSettings();
        List<String> refused = Stream.concat(SettingsConstraints.violations(settings, definition.getPlaceholders()).stream(),
                SettingsConstraints.unusableObjects(settings, definition.getPlaceholders(), objects).stream()).toList();
        if (!refused.isEmpty()) {
            throw new IllegalArgumentException("Invalid component settings: " + settings.getClass().getSimpleName() + " '"
                    + settings.getInstanceId() + "': " + String.join("; ", refused));
        }
    }

    private Optional<StoredComponentDefinition> find(ComponentDefinition definition) {
        return components.stream().filter(component -> component.isSameComponent(definition)).findFirst();
    }

    private StoredComponentDefinition require(ComponentDefinition definition) {
        return find(definition).orElseThrow(() -> new IllegalArgumentException("The engine has no " + describe(definition)));
    }

    private static List<String> namesOfThoseChoosing(ComponentDefinition component, Collection<FixSessionSettings> sessions) {
        return names(sessions.stream().filter(session -> chooses(session, component.getSettings())));
    }

    private static List<String> names(Stream<FixSessionSettings> sessions) {
        return sessions.map(session -> session.getFixSessionId().getQualifiedName()).sorted().toList();
    }

    private static String kindOf(ComponentDefinition component) {
        return ComponentDocuments.getKind(component.getSettings());
    }

    private static String describe(ComponentDefinition component) {
        return kindOf(component) + " '" + component.getSettings().getInstanceId() + "'";
    }

    @Value
    private static class SimulatedComponent implements StoredComponentDefinition {
        ComponentSettings<?> settings;
        Optional<String> document;
        Map<String, String> placeholders;

        static SimulatedComponent of(ComponentDefinition definition) {
            return new SimulatedComponent(definition.getSettings(), definition.getDocument(), definition.getPlaceholders());
        }

        @Override
        public String getComponentsStoreInstanceId() {
            return STORE;
        }
    }
}
