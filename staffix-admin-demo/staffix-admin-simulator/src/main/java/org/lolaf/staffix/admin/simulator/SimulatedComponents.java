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
import org.lolaf.staffix.api.InstanceProvider;
import org.lolaf.staffix.api.ObjectRegistry;
import org.lolaf.staffix.api.alerting.FixAlertsPublisherSettings;
import org.lolaf.staffix.api.components.ComponentDefinition;
import org.lolaf.staffix.api.components.EngineComponent;
import org.lolaf.staffix.api.logging.FixMessagesLoggerSettings;
import org.lolaf.staffix.api.pipeline.MessagesPipelineSettings;
import org.lolaf.staffix.api.session.FixSessionSettings;
import org.lolaf.staffix.api.session.plugins.FixSessionsPluginSettings;
import org.lolaf.staffix.api.stores.FixMessagesStoreSettings;
import org.lolaf.staffix.components.document.ComponentDocuments;
import org.lolaf.staffix.settings.constraints.SettingsConstraints;
import org.lolaf.staffix.stores.messages.file.FileMessageStoreSettings;

import java.util.Collection;
import java.util.List;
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
    private final List<EngineComponent> components;

    SimulatedComponents(List<? extends InstanceProvider<?>> settings, ObjectRegistry objects) {
        this.objects = objects;
        this.components = new CopyOnWriteArrayList<>(settings.stream().map(each -> new SimulatedComponent(each, Optional.empty())).toList());
    }

    List<EngineComponent> all() {
        return List.copyOf(components);
    }

    <S> Stream<S> settingsOf(Class<S> kind) {
        return components.stream().map(EngineComponent::getSettings).filter(kind::isInstance).map(kind::cast);
    }

    static boolean chooses(FixSessionSettings session, InstanceProvider<?> component) {
        return choices(session, component).stream().anyMatch(choice -> choice.test(component));
    }

    void add(ComponentDefinition added, Collection<FixSessionSettings> sessions) {
        requireValid(added.getSettings());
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
        components.add(new SimulatedComponent(added.getSettings(), added.getDocument()));
    }

    void replace(ComponentDefinition replacement, boolean acceptMessagesLoss, Collection<FixSessionSettings> sessions) {
        requireValid(replacement.getSettings());
        EngineComponent current = require(replacement);
        List<String> users = namesOfThoseChoosing(current, sessions);
        if (current.getSettings() instanceof FixMessagesStoreSettings && !users.isEmpty() && !acceptMessagesLoss
                && !isSameStorage(current.getSettings(), replacement.getSettings())) {
            throw new IllegalStateException("Replacing " + describe(current) + " may lose the stored messages and sequence numbers of its"
                    + " sessions, as the new one does not store in the same place: " + users);
        }
        components.set(components.indexOf(current), new SimulatedComponent(replacement.getSettings(), replacement.getDocument()));
    }

    /**
     * @param sessions as their store has them
     * @param running  as they run, which differs while a change is pending
     */
    void remove(ComponentDefinition removed, Collection<FixSessionSettings> sessions, Collection<FixSessionSettings> running) {
        EngineComponent current = require(removed);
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

    private static List<Predicate<InstanceProvider<?>>> choices(FixSessionSettings session, InstanceProvider<?> ofTheKindOf) {
        return switch (ofTheKindOf) {
            case FixMessagesStoreSettings store -> List.of(named(session.getFixMessageStoreInstanceId()));
            case FixMessagesLoggerSettings logger -> List.of(named(session.getFixMessageLoggerInstanceId()));
            case MessagesPipelineSettings pipeline -> List.of(named(session.getFixMessagesPipelineInstanceId()));
            case FixAlertsPublisherSettings publisher -> List.of(named(session.getFixAlertsPublisherInstanceId()));
            case FixSessionsPluginSettings<?> plugin -> session.getFixSessionPluginsInstanceIds().entrySet().stream()
                    .map(chosen -> named(chosen.getValue()).and(component -> component instanceof FixSessionsPluginSettings<?> candidate
                            && candidate.getPluginTypes().contains(chosen.getKey())))
                    .toList();
            default -> List.of();
        };
    }

    private static Predicate<InstanceProvider<?>> named(String instanceId) {
        return component -> component.getInstanceId().equals(instanceId);
    }

    private static boolean isSameStorage(InstanceProvider<?> current, InstanceProvider<?> replacement) {
        return current instanceof FileMessageStoreSettings files && replacement instanceof FileMessageStoreSettings others
                && files.getStorageDirectoryPath().equals(others.getStorageDirectoryPath());
    }

    /**
     * An engine always has a messages pipeline, its own.
     */
    private boolean isFirstOfItsKind(ComponentDefinition added) {
        return !(added.getSettings() instanceof MessagesPipelineSettings)
                && components.stream().noneMatch(component -> kindOf(component).equals(kindOf(added)));
    }

    private void requireValid(InstanceProvider<?> settings) {
        List<String> refused = Stream.concat(SettingsConstraints.violations(settings).stream(),
                SettingsConstraints.references(settings).entrySet().stream().flatMap(reference -> {
                    try {
                        objects.get(reference.getValue());
                        return Stream.empty();
                    } catch (IllegalArgumentException notRegistered) {
                        return Stream.of(reference.getKey() + ": " + notRegistered.getMessage());
                    }
                })).toList();
        if (!refused.isEmpty()) {
            throw new IllegalArgumentException("Invalid component settings: " + settings.getClass().getSimpleName() + " '"
                    + settings.getInstanceId() + "': " + String.join("; ", refused));
        }
    }

    private Optional<EngineComponent> find(ComponentDefinition definition) {
        return components.stream().filter(component -> component.isSameComponent(definition)).findFirst();
    }

    private EngineComponent require(ComponentDefinition definition) {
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
    private static class SimulatedComponent implements EngineComponent {
        InstanceProvider<?> settings;
        Optional<String> document;

        @Override
        public String getComponentsStoreInstanceId() {
            return STORE;
        }
    }
}
