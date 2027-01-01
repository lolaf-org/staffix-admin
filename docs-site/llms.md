# staffix-admin

> Web admin console for staffix FIX engines, with session control and settings, metrics, FIX logs and high availability.

staffix-admin is a web console for [staffix](https://staffix.lolaf.org/) FIX engines. Engines announce themselves to
it through staffix's HTTP admin API connector; operators then see every session of every engine, control and
configure them, and read their metrics and FIX logs from Prometheus, Elasticsearch, ClickHouse or Loki, where staffix
exports them through OpenTelemetry. The browser only talks to the console, never to an engine.

- Spring Boot 4 on Java 21, React with Ant Design: one executable jar, or the Docker image
  `ghcr.io/lolaf-org/staffix-admin`.
- Backends, secret schemes, the audit sink and the configuration store are plugins.
- Source: https://github.com/lolaf-org/staffix-admin, Apache License 2.0.

## Docs

- [Overview](index.md): what the console does, and how to run a release or the demo
- [Installation](installation.md): How do I install the console, create its users and run it in Docker?
- [Connecting engines](connecting-engines.md): How do I get an engine's sessions, metrics and FIX logs into the console?
- [Running in production](production.md): What do I settle before others reach the console, and how do I run, log, health-check, back up and upgrade it?
- [Screenshots](screenshots.md): What do the console's main views look like?
- [Sessions](sessions.md): What do the colours mean, and how do I log a session on, reset its numbers, edit its settings, send messages or see its availability?
- [Alerts](alerts.md): Where do alerts show, what do their levels and states mean, and when can I clear one?
- [High availability](high-availability.md): How do I see a pair of nodes, tell whether a session is protected, and switch over or take a node into maintenance?
- [Components](components.md): How do I see what an engine runs with, and add, change or remove its stores, loggers, pipelines, alerts publishers and session plugins while it runs?
- [Metrics](metrics.md): Which meters can I chart, and what sets the finest rate a chart can show?
- [Logs and trace](logs-and-trace.md): How do I search FIX logs, decode a message, follow an order across engines, and what does a search cost the backend?
- [Configuration](configuration.md): Which settings does the console take, and what are their defaults?
- [Connectors](connectors.md): How does the console find each session's metrics and logs, and where do I keep the backends' credentials?
- [Backends](backends.md): What do Prometheus, Loki, Elasticsearch, ClickHouse and the OpenTelemetry collector need so the console can read what staffix exports?
- [Security](security.md): How do operators and engines log in, what does each role allow, what is audited, and how do I turn on TLS?
- [Plugins](plugins.md): How do I add a backend, a secret scheme, an audit sink or a configuration store?
- [Development](development.md): How is the code organised, how do I build it, and how do I work on the UI with hot reload?
