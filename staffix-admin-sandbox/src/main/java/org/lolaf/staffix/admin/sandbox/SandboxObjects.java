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

import lombok.RequiredArgsConstructor;
import lombok.experimental.UtilityClass;
import org.lolaf.staffix.api.FixEngineBuilder;
import org.lolaf.staffix.api.ObjectRef;
import org.lolaf.staffix.api.logging.LogObfuscator;
import org.lolaf.staffix.api.logging.LoggedMessageFilter;
import org.lolaf.staffix.api.msg.MessageType;
import org.lolaf.staffix.api.stores.StoredMessageFilter;
import org.lolaf.staffix.stores.loggers.otlp.OtlpMessagesLoggerSettings;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Several objects of each type, for the console to offer a choice in the settings of loggers and message stores. Some have no
 * description or are for one component only, to show the difference.
 */
@UtilityClass
class SandboxObjects {

    private final Set<String> QUOTES = Set.of("R", "S");
    private final String NEWS = "B";
    private final String HEARTBEAT = "0";

    void register(FixEngineBuilder.FixEngineBuilderBuilder<?, ?> builder) {
        builder.registerObject(ObjectRef.of("heartbeatsNotLogged", LoggedMessageFilter.class).describedAs("Leaves heartbeats out"),
                (type, event) -> HEARTBEAT.equals(type.code()));
        builder.registerObject(ObjectRef.of("quotesNotLogged", LoggedMessageFilter.class).describedAs("Leaves quotes out, over OTLP only")
                .forComponents(OtlpMessagesLoggerSettings.class), (type, event) -> QUOTES.contains(type.code()));
        builder.registerObject(ObjectRef.of("adminMessagesNotLogged", LoggedMessageFilter.class), (type, event) -> type.isAdmin());
        builder.registerObject(ObjectRef.of("quotesNotStored", StoredMessageFilter.class).describedAs("Leaves quotes out"),
                (type, message) -> QUOTES.contains(type.code()));
        builder.registerObject(ObjectRef.of("newsNotStored", StoredMessageFilter.class), (type, message) -> NEWS.equals(type.code()));
        builder.registerObject(ObjectRef.of("clOrdIdMasked", LogObfuscator.class).describedAs("Masks ClOrdID (11)"), new FieldObfuscator("11"));
        builder.registerObject(ObjectRef.of("quoteIdMasked", LogObfuscator.class).describedAs("Masks QuoteID (117)"), new FieldObfuscator("117"));
    }

    @RequiredArgsConstructor
    private static class FieldObfuscator extends LogObfuscator.AbstractLogObfuscator {

        private final byte[] fieldStart;

        FieldObfuscator(String tag) {
            this((tag + "=").getBytes(StandardCharsets.US_ASCII));
        }

        @Override
        public boolean isForMessageType(MessageType messageType) {
            return !messageType.isAdmin();
        }

        @Override
        protected int getFieldNumberCharsLen() {
            return fieldStart.length - 1;
        }

        @Override
        protected boolean positionMatchesFieldStart(ByteBuffer message, int position) {
            if (position == message.position() || message.get(position - 1) != FIELD_SEPARATOR_CHAR || position + fieldStart.length > message.limit()) {
                return false;
            }
            for (int i = 0; i < fieldStart.length; i++) {
                if (message.get(position + i) != fieldStart[i]) {
                    return false;
                }
            }
            return true;
        }
    }
}
