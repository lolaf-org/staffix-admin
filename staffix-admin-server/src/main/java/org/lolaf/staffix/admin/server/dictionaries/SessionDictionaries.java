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
package org.lolaf.staffix.admin.server.dictionaries;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.lolaf.staffix.admin.server.engines.EngineGateway;
import org.lolaf.staffix.admin.server.engines.GatewayException;
import org.lolaf.staffix.admin.server.engines.SessionRef;
import org.lolaf.staffix.admin.server.ha.HaPairs;
import org.lolaf.staffix.admin.server.web.TelemetryProblems;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The dictionaries sessions use. A node that no longer leads serves no session, yet the messages it logged while it led
 * are still read: its pair's leader, which runs the same sessions, answers for it.
 */
@Component
@RequiredArgsConstructor
public class SessionDictionaries {

    private final EngineGateway gateway;
    private final DictionaryCache dictionaryCache;
    private final HaPairs pairs;

    /**
     * @throws GatewayException when neither the engine nor its leader has the session
     */
    public List<FixDictionary> of(SessionRef config) {
        return orFromLeader(config.getEngineId(), engineId -> {
            SessionRef onEngine = SessionRef.of(engineId, config.getGroup(), config.getSessionId());
            return load(engineId, gateway.getDictionaries(onEngine));
        });
    }

    /**
     * Each dictionary once, of every session of the engine, of a group, or of one session.
     */
    public List<FixDictionary> inScope(String engineId, @Nullable String group, @Nullable String sessionId) {
        TelemetryProblems.requireGroupForSession(group, sessionId);
        return orFromLeader(engineId, id -> load(id, refsInScope(id, group, sessionId)));
    }

    private List<FixDictionary> orFromLeader(String engineId, Function<String, List<FixDictionary>> lookup) {
        try {
            List<FixDictionary> own = lookup.apply(engineId);
            return own.isEmpty() ? pairs.otherLeader(engineId).map(lookup).orElse(own) : own;
        } catch (GatewayException e) {
            Optional<String> leader = pairs.otherLeader(engineId);
            return lookup.apply(leader.orElseThrow(() -> e));
        }
    }

    private List<DictionaryRef> refsInScope(String engineId, @Nullable String group, @Nullable String sessionId) {
        return gateway.listGroups(engineId).stream()
                .filter(g -> group == null || g.getGroup().equals(group))
                .flatMap(g -> g.getSessions().stream())
                .flatMap(session -> session.getConfigIds().stream()
                        .filter(configId -> sessionId == null || configId.equals(sessionId))
                        .map(configId -> SessionRef.of(engineId, session.getGroup(), configId)))
                .flatMap(config -> gateway.getDictionaries(config).stream())
                .toList();
    }

    private List<FixDictionary> load(String engineId, List<DictionaryRef> refs) {
        return refs.stream()
                .collect(Collectors.toMap(DictionaryRef::getHash, Function.identity(), (a, b) -> a, LinkedHashMap::new))
                .values().stream()
                .map(ref -> dictionaryCache.get(engineId, ref))
                .toList();
    }
}
