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
package org.lolaf.staffix.admin.server.audit;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.lolaf.staffix.admin.audit.AuditEntry;
import org.lolaf.staffix.admin.audit.AuditOutcome;
import org.lolaf.staffix.admin.audit.AuditSink;
import org.lolaf.staffix.admin.server.engines.SessionRef;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;

import java.time.Clock;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Records every change an operator makes, or tries to make, to each {@link AuditSink} bean. The console refuses to
 * start without one: changes would go unrecorded.
 */
@Slf4j
@Component
public class AuditLog {

    private final List<AuditSink> sinks;
    private final Clock clock;

    AuditLog(ObjectProvider<AuditSink> sinks, Clock clock) {
        this.sinks = sinks.orderedStream().toList();
        if (this.sinks.isEmpty()) {
            throw new IllegalStateException("No audit sink: put an AuditSink plugin, such as staffix-admin-audit-log, in plugins/");
        }
        this.clock = clock;
    }

    public void record(SessionRef session, String operation, Runnable action) {
        recordFailure(session, operation, () -> {
            action.run();
            return operation;
        });
        write(entry(session, operation).outcome(AuditOutcome.OK).build());
    }

    /**
     * As {@link #record(SessionRef, String, Runnable)}, for an action on an engine as a whole.
     */
    public void record(String engineId, String operation, Runnable action) {
        record(engineId, operation, () -> {
            action.run();
            return operation;
        }, done -> done);
    }

    /**
     * For an action whose outcome describes it, such as what a save changed; {@code attempted} describes a failure.
     */
    public <T> T record(String attempted, Supplier<T> action, Function<T, String> done) {
        return record(null, attempted, action, done);
    }

    /**
     * As {@link #record(String, Supplier, Function)}, for an action on an engine as a whole.
     */
    public <T> T record(@Nullable String engineId, String attempted, Supplier<T> action, Function<T, String> done) {
        T result = recordFailure(engineId, attempted, action);
        write(entry(done.apply(result)).engineId(engineId).outcome(AuditOutcome.OK).build());
        return result;
    }

    /**
     * For what an operation needs before it is carried out, such as reading what it changes: only a failure is recorded.
     */
    public <T> T recordFailure(SessionRef session, String operation, Supplier<T> action) {
        return recordFailure(() -> entry(session, operation), action);
    }

    /**
     * As {@link #recordFailure(SessionRef, String, Supplier)}, for an operation on an engine as a whole.
     */
    public <T> T recordFailure(@Nullable String engineId, String operation, Supplier<T> action) {
        return recordFailure(() -> entry(operation).engineId(engineId), action);
    }

    private <T> T recordFailure(Supplier<AuditEntry.AuditEntryBuilder> attempted, Supplier<T> action) {
        try {
            return action.get();
        } catch (RuntimeException e) {
            write(attempted.get().outcome(AuditOutcome.FAILED).reason(reason(e)).build());
            throw e;
        }
    }

    private AuditEntry.AuditEntryBuilder entry(SessionRef session, String operation) {
        return entry(operation)
                .engineId(session.getEngineId())
                .group(session.getGroup())
                .sessionId(session.getSessionId());
    }

    private AuditEntry.AuditEntryBuilder entry(String operation) {
        return AuditEntry.builder().at(clock.instant()).user(currentUser()).operation(operation);
    }

    private void write(AuditEntry entry) {
        for (AuditSink sink : sinks) {
            try {
                sink.record(entry);
            } catch (RuntimeException e) {
                log.error("Audit sink {} lost the entry of {} by {}", sink.getClass().getName(), entry.getOperation(), entry.getUser(), e);
            }
        }
    }

    private static String currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? "?" : authentication.getName();
    }

    private static @Nullable String reason(RuntimeException e) {
        if (e instanceof ErrorResponse errorResponse && errorResponse.getBody().getDetail() != null) {
            return errorResponse.getBody().getDetail();
        }
        return e.toString();
    }
}
