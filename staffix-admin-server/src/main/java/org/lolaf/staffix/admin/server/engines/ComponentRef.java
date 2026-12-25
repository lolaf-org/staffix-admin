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

import lombok.Value;
import org.jspecify.annotations.Nullable;

/**
 * A component an engine can change while it runs, such as {@code messages-store 'default'}.
 */
@Value(staticConstructor = "of")
public class ComponentRef {
    String engineId;
    String kind;
    String instanceId;
    /**
     * Tells apart session plugins of different types sharing an instance id; null when there is only one.
     */
    @Nullable String type;

    /**
     * As staffix names it in its own errors, the engine left out.
     */
    @Override
    public String toString() {
        return kind + " '" + instanceId + "'" + (type == null ? "" : " of type " + type);
    }
}
