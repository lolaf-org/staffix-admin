# staffix-admin

[![build](https://github.com/lolaf-org/staffix-admin/actions/workflows/build.yml/badge.svg)](https://github.com/lolaf-org/staffix-admin/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/org.lolaf.staffix.admin/staffix-admin-connector-spi)](https://central.sonatype.com/artifact/org.lolaf.staffix.admin/staffix-admin-connector-spi)
[![Quality gate status](https://sonarcloud.io/api/project_badges/measure?project=lolaf-org_staffix-admin&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=lolaf-org_staffix-admin)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE.txt)
[![Documentation](https://img.shields.io/badge/docs-staffix--admin.lolaf.org-blue.svg)](https://staffix-admin.lolaf.org/)

A web admin console for [staffix](https://staffix.lolaf.org/) FIX engines: see every session of every
engine at a glance, control and configure them, and read their metrics and FIX logs, from one place.

![The sessions page: every session of every engine, coloured by status](docs/images/sessions-overview.png)

## Main facts

- **One console, many engines.** Engines announce themselves through staffix's HTTP admin API: nothing to register
  by hand. The console calls each engine with the token it announced.
- **The browser only talks to the console.** Engine URLs and tokens never reach it.
- **Telemetry from your backends, not from the engines.** Metrics come from Prometheus, Elasticsearch or ClickHouse,
  FIX logs from Loki, Elasticsearch or ClickHouse, as staffix exports them through OpenTelemetry. Searching days of
  logs never loads an engine.
- **Pluggable.** Backends, secret schemes, the audit sink and the configuration store are plugins: jars dropped into
  `plugins/`.
- **Roles and audit.** Operators log in through JAAS as `READER` or `WRITER`; every change, and every refused one, is
  audited.
- **Stack.** Spring Boot 4 on Java 21, React with Ant Design; one executable jar, or a Docker image.

## Features

- **Sessions overview**: every session of every engine, coloured by status (logged in, outside session time, logged
  out by an operator, down within session time), with counts, filters and search.
- **Session control**: log on and out, set sequence numbers, sequence resets, switch an initiator to a backup.
- **Session settings**: edit a session's settings in a form built from the engine's own schema; add and remove
  acceptor sessions.
- **Send messages**: inject application messages into a session, one per line.
- **Availability**: a session's status over time and its availability within session time.
- **High availability**: a pair of nodes as one card, each session's replication state, followers and their lag,
  replication charts, switchover, maintenance and re-sync.
- **Alerts**: what each engine raises, shown on the sessions, in a session's panel and on an alerts page, with its
  runbook.
- **Metrics**: message rates and latencies, round-trip time, clock offset, and the application's own timers, gauges
  and counters.
- **Logs**: search FIX messages by text, type and direction, decode them with the session's dictionary, export them
  as CSV.
- **Order trace**: follow an order by any of its ids across sessions and engines, from request to fill and drop copy.
- **Connectors**: declare the metrics and logs backends, and which sessions read which, from the UI.

## Quick start

Run a release with Docker, then open http://localhost:8080 and log in as `admin` (password `admin`):

```shell
docker run -p 8080:8080 -v staffix-admin-data:/data ghcr.io/lolaf-org/staffix-admin:latest
```

Or, with Java 21, from the archive of the [latest release](https://github.com/lolaf-org/staffix-admin/releases/latest):

```shell
VERSION=0.9.1
curl -LO https://github.com/lolaf-org/staffix-admin/releases/download/v$VERSION/staffix-admin-$VERSION.tar.gz
tar xzf staffix-admin-$VERSION.tar.gz
staffix-admin/bin/staffix-admin.sh
```

Change the `admin` and `engine` passwords before anyone else can reach it (see
[Installation](docs/installation.md#the-distribution)), then
[connect your engines](docs/connecting-engines.md). Before running it in production, see
[Running in production](docs/production.md).

### Demo

The demo runs the console against three simulated engines with generated metrics and logs; it builds from source:

```shell
git clone https://github.com/lolaf-org/staffix-admin.git
cd staffix-admin
./mvnw install -DskipTests
cd staffix-admin-demo
docker compose up
```

Open http://localhost:8080 and log in as `reader` or `writer`, whose password is their name. Without Docker, see the
[demo's README](staffix-admin-demo/README.md). To try the console with real engines, Prometheus, Loki, Elasticsearch
or ClickHouse, see the [sandbox](staffix-admin-sandbox/README.md).

## Documentation

Also published at [staffix-admin.lolaf.org](https://staffix-admin.lolaf.org/).

| Guide | |
|---|---|
| [Installation](docs/installation.md) | Distribution, users, Docker image |
| [Connecting engines](docs/connecting-engines.md) | Engine user, admin API, OTLP exports, collector, connector |
| [Running in production](docs/production.md) | Checklist, service, logs, health checks, backups, upgrades |
| [Screenshots](docs/screenshots.md) | The console's main views |
| [Sessions](docs/sessions.md) | Statuses, control, settings, sending, availability |
| [Alerts](docs/alerts.md) | Alerts page, bells, a session's probes, clearing |
| [High availability](docs/high-availability.md) | Pairs, replication state, switchover, maintenance, re-sync |
| [Metrics](docs/metrics.md) | Meters, periods, rate windows, replication charts |
| [Logs and trace](docs/logs-and-trace.md) | Log search, decoding, CSV, order trace |
| [Configuration](docs/configuration.md) | Every setting and its default |
| [Connectors](docs/connectors.md) | Metrics and logs backends, `console.yaml`, credentials |
| [Backends](docs/backends.md) | Prometheus, Loki, Elasticsearch, ClickHouse and OpenTelemetry collector setup |
| [Security](docs/security.md) | Logins, roles, engine announcements, audit, TLS |
| [Plugins](docs/plugins.md) | Adding backends, secret schemes, audit sinks, stores |
| [Development](docs/development.md) | Modules, build, API contract, UI hot reload |
