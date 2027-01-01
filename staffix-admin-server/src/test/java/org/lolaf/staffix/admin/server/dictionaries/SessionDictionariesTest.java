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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lolaf.staffix.admin.server.engines.EngineGateway;
import org.lolaf.staffix.admin.server.engines.GatewayException;
import org.lolaf.staffix.admin.server.engines.SessionRef;
import org.lolaf.staffix.admin.server.ha.HaPairs;
import org.lolaf.staffix.admin.server.sessions.SessionGroup;
import org.lolaf.staffix.admin.server.sessions.SessionSummary;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SessionDictionariesTest {

    private static final SessionRef ON_FOLLOWER = SessionRef.of("follower", "alpha", "trading");
    private static final SessionRef ON_LEADER = SessionRef.of("leader", "alpha", "trading");
    private static final DictionaryRef REF = DictionaryRef.of("fix", "hash");

    private final EngineGateway gateway = mock(EngineGateway.class);
    private final DictionaryCache cache = mock(DictionaryCache.class);
    private final HaPairs pairs = mock(HaPairs.class);
    private final FixDictionary dictionary = mock(FixDictionary.class);
    private final SessionDictionaries dictionaries = new SessionDictionaries(gateway, cache, pairs);

    @BeforeEach
    void setUp() {
        SessionSummary session = mock(SessionSummary.class);
        when(session.getGroup()).thenReturn("alpha");
        when(session.getConfigIds()).thenReturn(List.of("trading"));
        when(gateway.listGroups("leader")).thenReturn(List.of(SessionGroup.builder().group("alpha").session(session).build()));
        when(gateway.listGroups("follower")).thenReturn(List.of());
        when(gateway.getDictionaries(ON_LEADER)).thenReturn(List.of(REF));
        when(gateway.getDictionaries(ON_FOLLOWER)).thenThrow(GatewayException.unknownSession(ON_FOLLOWER));
        when(cache.get("leader", REF)).thenReturn(dictionary);
        when(pairs.otherLeader(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void aFollowersSessionIsReadWithItsLeadersDictionaries() {
        when(pairs.otherLeader("follower")).thenReturn(Optional.of("leader"));

        assertThat(dictionaries.of(ON_FOLLOWER)).containsExactly(dictionary);
        assertThat(dictionaries.inScope("follower", null, null)).containsExactly(dictionary);
        assertThat(dictionaries.inScope("follower", "alpha", "trading")).containsExactly(dictionary);
    }

    @Test
    void aStoppedNodesMessagesAreReadWithItsLeadersDictionaries() {
        when(pairs.otherLeader("follower")).thenReturn(Optional.of("leader"));
        when(gateway.listGroups("follower")).thenThrow(GatewayException.unavailable("follower", new RuntimeException("down")));

        assertThat(dictionaries.inScope("follower", null, null)).containsExactly(dictionary);
    }

    @Test
    void anEngineWithTheSessionAnswersForItself() {
        assertThat(dictionaries.of(ON_LEADER)).containsExactly(dictionary);
        assertThat(dictionaries.inScope("leader", null, null)).containsExactly(dictionary);
        verify(pairs, never()).otherLeader(any());
    }

    @Test
    void withoutALeaderTheEnginesOwnAnswerStands() {
        assertThat(dictionaries.inScope("follower", null, null)).isEmpty();
        assertThatThrownBy(() -> dictionaries.of(ON_FOLLOWER)).isInstanceOf(GatewayException.class).hasMessageContaining("follower");
    }
}
