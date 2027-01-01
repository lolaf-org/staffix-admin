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

/**
 * Where the sandbox engines send their telemetry, store their messages, post their alerts and announce themselves;
 * each is a system property of the same name, with the defaults matching the docker stack and a console started
 * locally with the development users. A blank property takes the default, as {@code exec:exec} forwards each one
 * whether set or not, and is then set to it, for the placeholders of the components' files to resolve.
 */
record SandboxSettings(String consoleUrl, String consoleUsername, String consolePassword, int adminApiPort, String otlpUrl,
                       String jdbcUrl, String jdbcUsername, String jdbcPassword, String alertmanagerUrl) {

    static SandboxSettings fromSystemProperties() {
        return new SandboxSettings(
                property("consoleUrl", "http://localhost:8080"),
                property("consoleUsername", "engine"),
                property("consolePassword", "engine"),
                Integer.getInteger("adminApiPort", 8686),
                property("otlpUrl", "http://localhost:4318"),
                property("jdbcUrl", "jdbc:postgresql://localhost:5432/staffix"),
                property("jdbcUsername", "staffix"),
                property("jdbcPassword", "staffix"),
                property("alertmanagerUrl", "http://localhost:9093"));
    }

    private static String property(String name, String defaultValue) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            System.setProperty(name, defaultValue);
            return defaultValue;
        }
        return value;
    }

    /**
     * Replaces the addresses components connect to by the system properties they come from.
     */
    String withPlaceholders(String document) {
        return document.replace(otlpUrl, "${sysprop:otlpUrl}").replace(alertmanagerUrl, "${sysprop:alertmanagerUrl}");
    }
}
