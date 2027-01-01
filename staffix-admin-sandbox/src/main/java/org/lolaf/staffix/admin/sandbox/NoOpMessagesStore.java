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

import lombok.Getter;
import org.lolaf.ringos.Deadline;
import org.lolaf.staffix.api.ObjectRegistry;
import org.lolaf.staffix.api.Startable;
import org.lolaf.staffix.api.alerting.Probes;
import org.lolaf.staffix.api.components.ComponentFactory;
import org.lolaf.staffix.api.msg.MessageType;
import org.lolaf.staffix.api.session.FixSessionId;
import org.lolaf.staffix.api.stores.FixMessagesStore;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Drops every message and keeps only the sequence numbers, in memory, without which a session could not run.
 */
public class NoOpMessagesStore extends Startable.SimpleStartable<FixMessagesStore> implements FixMessagesStore {

    @Getter
    private final String instanceId;
    private final Map<FixSessionId, FixSessionMessagesStore> sessionsStores;

    NoOpMessagesStore(NoOpMessagesStoreSettings settings) {
        this.instanceId = settings.getInstanceId();
        this.sessionsStores = new ConcurrentHashMap<>();
    }

    @Override
    public FixSessionMessagesStore getStore(FixSessionId fixSessionId, Probes probes) {
        return sessionsStores.computeIfAbsent(fixSessionId, id -> new NoOpSessionMessagesStore());
    }

    @Override
    protected void startMe() {
        // nothing to do
    }

    @Override
    protected void stopMe(Deadline stopDeadline) {
        sessionsStores.clear();
    }

    public static class Factory implements ComponentFactory<FixMessagesStore, NoOpMessagesStoreSettings> {

        @Override
        public Class<NoOpMessagesStoreSettings> getSettingsClass() {
            return NoOpMessagesStoreSettings.class;
        }

        @Override
        public FixMessagesStore newInstance(NoOpMessagesStoreSettings settings, ObjectRegistry objects) {
            return new NoOpMessagesStore(settings);
        }
    }

    private static class NoOpSessionMessagesStore extends Startable.VoidStartable<FixSessionMessagesStore>
            implements FixSessionMessagesStore {

        private final AtomicLong incomingSeqNum;
        private final AtomicLong outgoingSeqNum;

        NoOpSessionMessagesStore() {
            this.incomingSeqNum = new AtomicLong(1);
            this.outgoingSeqNum = new AtomicLong(1);
        }

        @Override
        public String getShortName() {
            return "no-op";
        }

        @Override
        public boolean filter(MessageType messageType, ByteBuffer message) {
            return false;
        }

        @Override
        public void resetSequenceNumbers() {
            incomingSeqNum.set(1);
            outgoingSeqNum.set(1);
        }

        @Override
        public long getIncomingSeqNum() {
            return incomingSeqNum.get();
        }

        @Override
        public long getOutgoingSeqNum() {
            return outgoingSeqNum.get();
        }

        @Override
        public long getNextOutgoingSeqNum() {
            return outgoingSeqNum.getAndIncrement();
        }

        @Override
        public void storeNextIncomingSeqNum(long nextIncomingSeqNum) {
            incomingSeqNum.set(nextIncomingSeqNum);
        }

        @Override
        public void storeNextOutgoingSeqNum(long nextOutgoingSeqNum) {
            outgoingSeqNum.set(nextOutgoingSeqNum);
        }

        @Override
        public void storeMessageSent(long sentSeqNum, ByteBuffer message) {
            outgoingSeqNum.set(sentSeqNum + 1);
        }

        @Override
        public void find(long startSequenceNumber, long stopSequenceNumber, StoreMessagesConsumer consumer) {
            // nothing was stored
        }
    }
}
