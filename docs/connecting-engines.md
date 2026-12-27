# Connecting engines

An engine shows up in the console once it announces itself, and its metrics and FIX logs show once it exports them
to a backend the console reads. This page walks through the whole path:

1. a console user for the engines to announce themselves with;
2. the engine's HTTP admin API, which announces it;
3. the engine's OTLP monitoring and messages logger, which export its metrics and FIX logs;
4. an OpenTelemetry collector and a backend, which receive and keep them;
5. a connector, which tells the console where to read them.

Steps 1 and 2 are enough to see and control the sessions. The engine side is documented in staffix: the snippets
below use its Spring Boot properties, and link the plain Java equivalent.

## 1. A console user for engines

Engines announce themselves as a console user with the `ENGINE` role, which can do nothing else. The distribution's
`config/users.properties` ships one, `engine`, whose password is its name: change it as described in
[Installation](installation.md#the-distribution). With your own JAAS module, map one of its principals to `ENGINE`
with `staffix.admin.security.role-mappings`: see [Security](security.md#logins-and-roles).

Keep this password as secret as an operator's: see [Engine announcements](security.md#engine-announcements).

## 2. The engine's admin API

Add `staffix-admin-api-http-spring-boot` to the engine and point its announcement at the console:

```properties
staffix.admin-api-http.port=8686
staffix.admin-api-http.announce-url=https://staffix-admin.example.com
staffix.admin-api-http.announce-username=engine
staffix.admin-api-http.announce-password=${STAFFIX_ADMIN_ENGINE_PASSWORD}
```

Without Spring Boot, use `staffix-admin-api-http-impl` and `HttpAdminApiSettings`: see staffix's
[runtime administration guide](https://staffix.lolaf.org/runtime-administration/#http-for-the-staffix-admin-console),
which also lists the other settings.

The engine announces its URL and a token every 30 seconds, and the console then calls it there: the console must
reach the engine on the admin API's port. Behind a proxy or a NAT, set
`staffix.admin-api-http.announce-advertised-url` to the URL the console reaches it at. To use HTTPS both ways, see
[TLS](security.md#tls).

The engine appears on the Sessions page within one announcement. If it does not, the engine logs why its announcement
failed before retrying, and the console logs a warning when it refuses one from an `ENGINE` user.

The console refuses an engine running a staffix older than 0.9.3. Such an engine logs the refusal and goes on
announcing itself until it is upgraded. From 0.9.3 on, an engine that a later console finds too old stops announcing
itself: after upgrading it, its restart announces it again. If it is the console that changed, for instance because
you went back to an earlier one, ask the engine to announce itself with a
[`POST v1/announce`](https://staffix.lolaf.org/runtime-administration/#http-for-the-staffix-admin-console) on its
admin API. That needs the engine's `staffix.admin-api-http.api-token` set beforehand: the token it otherwise generates
is only known to the console.

## 3. Metrics and FIX logs

The console reads metrics from what staffix's OTLP monitoring plugin exports, and FIX logs from what its OTLP messages
logger exports. Add `staffix-monitoring-micrometer-otlp-spring-boot` and `staffix-messages-logger-otlp-spring-boot`,
declare one instance of each, and name them from each session:

```properties
staffix.monitoring.otlp.instances.metrics.otlp-endpoint-url=http://otel-collector:4318/v1/metrics
staffix.monitoring.otlp.instances.metrics.base-time-unit=microseconds
staffix.messages-loggers-otlp.instances.fix-logs.otlp-endpoint-url=http://otel-collector:4318

# on each session, here of a memory store: staffix.sessions-settings-stores-memory.instances.<store>.sessions[0]
…sessions[0].fix-message-logger-instance-id=fix-logs
…sessions[0].fix-session-plugins-instance-ids.[org.lolaf.staffix.api.monitoring.FixSessionsMonitoringManager]=metrics
```

The monitoring exports every 10 seconds by default (its `step`), which sets the finest rate a chart can show: see
[Rate windows](backends.md#rate-windows). Round-trip time and clock offset need
[round-trip time (RTT) measurement](https://staffix.lolaf.org/network-monitoring/#turning-it-on) on the session and
the monitoring settings' `rttLatencyEnabled` and `clockOffsetEnabled`, which only the Java settings offer.

Without Spring Boot, and for every setting, see staffix's [Monitoring](https://staffix.lolaf.org/monitoring/#metrics)
and [Stores and loggers](https://staffix.lolaf.org/stores-and-loggers/#message-loggers). A session logging through
another logger, such as the slf4j or file one, has its logs shown as not collected: the console has nothing to read.

## 4. A collector and a backend

The engines send OTLP to an OpenTelemetry collector, which writes metrics and logs to the backends the console reads:
Prometheus, Elasticsearch or ClickHouse for metrics, Loki, Elasticsearch or ClickHouse for logs. Each needs some
settings on the collector or on the backend itself: see [Backends](backends.md). The sandbox's
`staffix-admin-sandbox/docker/conf` holds working configurations of each.

## 5. A connector

Declare each backend to the console as a [connector](connectors.md), from the Connectors tab, and make it the
default for metrics or logs, either for every engine or for one. **Test connection**, in the connector's form,
checks that the console reaches the backend.

A session's Metrics and Logs tabs then show its data. One that says "not collected" has no connector, or a messages
logger or monitoring plugin the console cannot read: see
[Which connector a session reads](connectors.md#which-connector-a-session-reads).
