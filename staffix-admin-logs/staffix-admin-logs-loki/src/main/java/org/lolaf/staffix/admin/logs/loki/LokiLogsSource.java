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
package org.lolaf.staffix.admin.logs.loki;

import org.jspecify.annotations.Nullable;
import org.lolaf.staffix.admin.logs.LogEntry;
import org.lolaf.staffix.admin.logs.LogQuery;
import org.lolaf.staffix.admin.logs.LogType;
import org.lolaf.staffix.admin.logs.LogsSource;
import org.lolaf.staffix.admin.logs.LogsSourceException;
import org.lolaf.staffix.api.monitoring.FixMessageDirection;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.util.StringUtils;

/**
 * Reads the FIX message logs staffix's OTLP logger sends to Loki. Its {@code fix.*} attributes arrive as structured
 * metadata, filtered in the pipeline, unless the deployment promotes them to index labels, which are matched in the
 * stream selector instead.
 */
public class LokiLogsSource implements LogsSource {

    private static final Pattern REGEX_METACHARACTER = Pattern.compile("[\\\\.+*?()|\\[\\]{}^$]");

    private final RestClient client;
    private final URI queryRangeUrl;
    private final URI labelsUrl;
    private final String streamSelectorMatchers;
    private final Set<LokiLabel> indexedLabels;

    public LokiLogsSource(LokiSettings properties, RestClient.Builder builder) {
        ClientHttpRequestFactory requestFactory = ClientHttpRequestFactoryBuilder.jdk().build(HttpClientSettings.defaults()
                .withTimeouts(properties.getTimeout(), properties.getTimeout())
                .withRedirects(HttpRedirects.DONT_FOLLOW));
        if (properties.getTenant() != null) {
            builder.defaultHeader("X-Scope-OrgID", properties.getTenant());
        }
        this.client = builder.requestFactory(requestFactory).build();
        String url = StringUtils.trimTrailingCharacter(properties.getUrl().toString(), '/');
        this.queryRangeUrl = URI.create(url + "/loki/api/v1/query_range");
        this.labelsUrl = URI.create(url + "/loki/api/v1/labels");
        String streamSelector = properties.getStreamSelector().strip();
        this.streamSelectorMatchers = streamSelector.substring(1, streamSelector.length() - 1).strip();
        this.indexedLabels = properties.getIndexedLabels();
    }

    /**
     * Lists the labels, which also checks the tenant of a multi-tenant Loki.
     */
    @Override
    public void testConnection() {
        try {
            client.get()
                    .uri(labelsUrl)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, failure) -> {
                        throw new LogsSourceException("Loki answered " + failure.getStatusCode().value() + ": "
                                + new String(failure.getBody().readAllBytes(), StandardCharsets.UTF_8).strip(), null);
                    })
                    .toBodilessEntity();
        } catch (ResourceAccessException e) {
            throw new LogsSourceException("Loki at " + labelsUrl + " did not answer", e);
        }
    }

    @Override
    public List<LogEntry> query(LogQuery query) {
        URI uri = UriComponentsBuilder.fromUri(queryRangeUrl)
                .queryParam("query", "{query}")
                .queryParam("start", nanos(query.getFrom()))
                .queryParam("end", nanos(query.getTo()))
                .queryParam("limit", query.getLimit())
                .queryParam("direction", "backward")
                .build(Map.of("query", logQl(query)));
        JsonNode response;
        try {
            response = client.get()
                    .uri(uri)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, failure) -> {
                        throw new LogsSourceException("Loki answered " + failure.getStatusCode().value() + ": "
                                + new String(failure.getBody().readAllBytes(), StandardCharsets.UTF_8).strip(), null);
                    })
                    .body(JsonNode.class);
        } catch (ResourceAccessException e) {
            throw new LogsSourceException("Loki at " + queryRangeUrl + " did not answer", e);
        }
        return entries(Objects.requireNonNull(response, "Loki answered no body"), query.getLimit());
    }

    private String logQl(LogQuery query) {
        List<String> selector = new ArrayList<>();
        if (!streamSelectorMatchers.isEmpty()) {
            selector.add(streamSelectorMatchers);
        }
        StringBuilder pipeline = new StringBuilder();
        if (query.getText() != null) {
            pipeline.append(" |= ").append(quote(query.getText()));
        }
        if (query.getFieldValues().size() == 1) {
            pipeline.append(" |= ").append(quote("=" + query.getFieldValues().iterator().next()));
        }
        if (!query.getFieldValues().isEmpty()) {
            pipeline.append(" |~ ").append(quote("(^|[|\\x01])[0-9]+=(" + anyOf(query.getFieldValues()) + ")([|\\x01]|$)"));
        }
        match(selector, pipeline, LokiLabel.FIX_EID, "=", query.getEngineId());
        if (query.getGroup() != null) {
            match(selector, pipeline, LokiLabel.FIX_SG, "=", query.getGroup());
        }
        if (query.getSessionId() != null) {
            match(selector, pipeline, LokiLabel.FIX_SN, "=", query.getSessionId());
        }
        if (!query.getTypes().isEmpty()) {
            matchTypes(selector, pipeline, query.getTypes());
        }
        if (!query.getMsgTypes().isEmpty()) {
            match(selector, pipeline, LokiLabel.FIX_MT, "=~", anyOf(query.getMsgTypes()));
        }
        return "{" + String.join(", ", selector) + "}" + pipeline;
    }

    // a pipeline regex never matches a missing label, so an event (no fix_md) needs an equality; a selector's does
    private void matchTypes(List<String> selector, StringBuilder pipeline, Collection<LogType> types) {
        List<String> directions = types.stream().map(LokiLogsSource::directionValue).sorted().toList();
        if (indexedLabels.contains(LokiLabel.FIX_MD)) {
            selector.add(LokiLabel.FIX_MD.label() + "=~" + quote(anyOf(directions)));
        } else {
            pipeline.append(" | ").append(directions.stream()
                    .map(direction -> LokiLabel.FIX_MD.label() + "=" + quote(direction))
                    .collect(Collectors.joining(" or ")));
        }
    }

    private void match(List<String> selector, StringBuilder pipeline, LokiLabel label, String operator, String value) {
        String matcher = label.label() + operator + quote(value);
        if (indexedLabels.contains(label)) {
            selector.add(matcher);
        } else {
            pipeline.append(" | ").append(matcher);
        }
    }

    private static String anyOf(Collection<String> values) {
        return values.stream()
                .sorted()
                .map(value -> REGEX_METACHARACTER.matcher(value).replaceAll("\\\\$0"))
                .collect(Collectors.joining("|"));
    }

    private static String quote(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + '"';
    }

    private static String nanos(Instant instant) {
        return instant.getEpochSecond() + String.format("%09d", instant.getNano());
    }

    private static List<LogEntry> entries(JsonNode response, int limit) {
        return response.path("data").path("result").valueStream()
                .flatMap(stream -> {
                    JsonNode labels = stream.path("stream");
                    return stream.path("values").valueStream().map(value -> LogEntry.builder()
                            .timestamp(instant(value.get(0).asString()))
                            .group(text(labels, "fix_sg"))
                            .sessionId(text(labels, "fix_sn"))
                            .type(LogType.ofDirectionValue(text(labels, LokiLabel.FIX_MD.label())))
                            .line(value.get(1).asString())
                            .build());
                })
                .sorted(Comparator.comparing(LogEntry::getTimestamp).reversed())
                .limit(limit)
                .toList();
    }

    private static @Nullable String text(JsonNode labels, String name) {
        JsonNode value = labels.get(name);
        return value == null ? null : value.asString();
    }

    // an event has no fix_md, which a label matcher sees as the empty value
    private static String directionValue(LogType type) {
        FixMessageDirection direction = type.getDirection();
        return direction == null ? "" : direction.getValue();
    }

    private static Instant instant(String epochNanos) {
        int split = epochNanos.length() - 9;
        return Instant.ofEpochSecond(Long.parseLong(epochNanos.substring(0, split)), Long.parseLong(epochNanos.substring(split)));
    }
}
