# staffix-admin sandbox

Staffix engines trading with each other, one of them a high availability group of three nodes, announced to a locally
running console, with their metrics in Prometheus and their FIX logs in Loki (or Elasticsearch, or ClickHouse). The
venues store their messages in Postgres and post their alerts to Prometheus Alertmanager. It builds with the console (see
[Building](../docs/development.md#building)).

## Run

```shell
# 1. Prometheus, Loki and the OpenTelemetry collector, with Postgres and Alertmanager (started with any profile)
(cd staffix-admin-sandbox/docker && docker compose --profile prometheus-loki up -d)

# 2. The console, with the sandbox users (reader, writer, engine; password = name), reading the sandbox's
#    Prometheus and Loki through its connectors
./mvnw install
(cd staffix-admin-sandbox/docker && docker compose --profile console-prometheus-loki up -d)
#    or from the working copy, with the connectors in data/ (git ignores it, so editing them changes no tracked file)
[ -f data/console.yaml ] || { mkdir -p data && cp staffix-admin-sandbox/console-prometheus-loki.yaml data/console.yaml; }
DIST=staffix-admin-dist/target/staffix-admin/staffix-admin
java -Dloader.path=$DIST/plugins -jar $DIST/staffix-admin.jar --staffix.admin.security.jaas-config=file:staffix-admin-sandbox/console/jaas.conf

# 3. The venue-y group (a witness and three engines, in the background), then the other engines
staffix-admin-sandbox/ha.sh start
./mvnw exec:exec -pl staffix-admin-sandbox
```

Open http://localhost:8080 and log in as `writer`. Stop the engines, then `staffix-admin-sandbox/ha.sh stop all`, then
`docker compose --profile prometheus-loki --profile console-prometheus-loki down` in `staffix-admin-sandbox/docker`;
add `-v` to also forget the connectors the containerized console stored.

The containerized console runs the distribution `./mvnw install` built, with the users of `docker/conf/console` and the
connectors of `console-prometheus-loki.yaml` (copied into its volume on first start). It uses host networking, so it
reaches the engines, Prometheus and Loki as the host does: Linux, or Docker Desktop with host networking enabled.

### Elasticsearch and Kibana

The `kibana` profile starts Elasticsearch, Kibana on :5601 and a second OpenTelemetry collector on port 4320, which
writes logs to the `logs-generic.otel-default` data stream and metrics to `metrics-generic.otel-default` (histograms
converted to delta, the only temporality Elasticsearch stores, and timers' `.max` gauges renamed `_max`, so the timers
map as histograms). Point the engines at it instead of the default collector:

```shell
(cd staffix-admin-sandbox/docker && docker compose --profile kibana up -d)
./mvnw exec:exec -pl staffix-admin-sandbox -DotlpUrl=http://localhost:4320
```

In Kibana, Discover the `logs-*` or `metrics-*` data views. The `console-es` profile runs the console with the
connectors of `console-es.yaml`, which read Elasticsearch by default (instead of `console-prometheus-loki`: both
listen on 8080). They need the distribution's `staffix-admin-logs-elasticsearch` and
`staffix-admin-metrics-elasticsearch` plugins, with `staffix-admin-logs-elasticsearch-common`, all in its `plugins/`:

```shell
(cd staffix-admin-sandbox/docker && docker compose --profile console-es up -d)
# or from the working copy (data/console.yaml replaced: keep a copy if you edited it)
mkdir -p data && cp staffix-admin-sandbox/console-es.yaml data/console.yaml
java -Dloader.path=$DIST/plugins -jar $DIST/staffix-admin.jar --staffix.admin.security.jaas-config=file:staffix-admin-sandbox/console/jaas.conf
```

Stop with `docker compose --profile kibana --profile console-es down`; add `-v` to also drop the indexed data and the
connectors this console stored.

### ClickHouse

The `clickhouse` profile starts ClickHouse (HTTP on :8123, user and password `otel`, database `otel`) and a third
OpenTelemetry collector on port 4321, whose `clickhouse` exporter creates the `otel_logs`, `otel_traces` and
`otel_metrics_<type>` tables. The `console-clickhouse` profile runs the console with the connectors of
`console-clickhouse.yaml`, which read ClickHouse by default (instead of the other consoles: all listen on 8080):

```shell
(cd staffix-admin-sandbox/docker && docker compose --profile clickhouse up -d)
./mvnw exec:exec -pl staffix-admin-sandbox -DotlpUrl=http://localhost:4321
(cd staffix-admin-sandbox/docker && docker compose --profile console-clickhouse up -d)
# or from the working copy (data/console.yaml replaced: keep a copy if you edited it)
mkdir -p data && cp staffix-admin-sandbox/console-clickhouse.yaml data/console.yaml
java -Dloader.path=$DIST/plugins -jar $DIST/staffix-admin.jar --staffix.admin.security.jaas-config=file:staffix-admin-sandbox/console/jaas.conf
# to query the tables yourself
(cd staffix-admin-sandbox/docker && docker compose exec clickhouse clickhouse-client --user otel --password otel --database otel)
```

Stop with `docker compose --profile clickhouse --profile console-clickhouse down`; add `-v` to also drop the data and
the connectors this console stored.

## What runs

| engine | initiates to | accepts from |
|---|---|---|
| `alpha-bank` | `venue-x.trading` (backup `trading-drp`, whose address nobody listens on), `venue-y.trading`, `venue-y.trading-2`, `venue-y.fixt-trading`, `venue-y.market-data` | `venue-x.drop-copy` |
| `venue-x` | `alpha-bank.drop-copy` | `alpha-bank.trading` |
| `venue-y-1`, `venue-y-2`, `venue-y-3` (group `venue-y`) | | `alpha-bank.trading`, `alpha-bank.trading-2`, `alpha-bank.fixt-trading`, `alpha-bank.market-data`, `alpha-bank.end-of-day` (outside its window), `gamma-fund.trading` (never connects) |

The bank asks for quotes every 200 ms and the venues answer; on one quote in five it buys at the offer with a
NewOrderSingle naming the quote, which the venue fills, and `venue-x` copies its fills on the drop copy. Tracing a
QuoteReqID (e.g. `venue-x-195`) in the Trace tab finds the request, the quote, the order, its fill and the drop copy,
on both engines. `venue-y` publishes News on `market-data` and `venue-x` on the drop copy. `fixt-trading` is FIXT.1.1 with FIX 5.0 SP2 application messages; every other session is FIX 4.4.
The applications publish their own meters through staffix's monitoring: the bank times `quote.round.trip` (a
QuoteRequest until its Quote, tag `venue`), counts `quotes.received` (the Quotes answering its requests, tag `venue`)
and reads `quotes.pending` from its requests in flight (a gauge read at each export); the venues time `quote.pricing` and set `quote.last.mid` on every quote (a gauge they set). All three engines share HTTP admin API port 8686. System properties `consoleUrl`,
`consoleUsername`, `consolePassword`, `adminApiPort` and `otlpUrl` override the defaults.

`venue-x` stores its messages in Postgres through staffix's JDBC store, and so does each `venue-y` node, through an
async messages pipeline that stores and logs off the sessions' threads, storing in batches so a follower stores a
snapshot in seconds; `alpha-bank` keeps them in memory. `venue-x` and each node have their own schema (`venue_x`,
`venue_y_1`, `venue_y_2`, `venue_y_3`) in the `staffix` database, recreated at each start from the DDL the build generates with
staffix's DDL plugin (a node restarted alone keeps its own). Both
venues post their alerts to Alertmanager, labelled `env=sandbox` (its UI on http://localhost:9093, which notifies
nobody); `alpha-bank` logs them. Stopping Postgres (`docker compose stop postgres`) raises `messages-store` on
`venue-x`'s sessions, a warning that turns major once the store's check finds the database down: their sent messages
are no longer stored, but each sequence number update still waits for the pool's 2 second timeout, so a busy session
can drop and log on again. `venue-y`'s sessions keep trading on the pipeline's queue and raise
`async-store-resource` instead. Once Postgres is back (`docker compose start postgres`), the alerts clear after 30
seconds. Stopping the OpenTelemetry collector (`docker compose stop otel-collector`) raises `messages-logger` on
every session the same way, `async-logger-resource` on `venue-y`'s, cleared 30 seconds after it is started again.
System properties `jdbcUrl`, `jdbcUsername`, `jdbcPassword` and `alertmanagerUrl` override the defaults.

`venue-x-gateway`'s sessions live in Postgres too, in `venue_x.fix_sessions_settings` through staffix's JDBC session
settings store: one row per session, its settings as JSON. Unlike the messages tables, that table is kept across runs,
so sessions added, edited or removed from the console survive a restart. The first start seeds it with the gateway's
sessions, through the store itself; later starts read whatever the table holds, and seed it again only once it is
empty. Edit a row by hand and reload the store from the console to see the change reach the engine:

```shell
(cd staffix-admin-sandbox/docker && docker compose exec postgres psql -U staffix -c \
  "select qualified_name, session_type, version, updated_at from venue_x.fix_sessions_settings")
# back to the seeded sessions at the next start
(cd staffix-admin-sandbox/docker && docker compose exec postgres psql -U staffix -c "drop table venue_x.fix_sessions_settings")
```

Every engine registers several log filters, store filters and log obfuscators, and those storing in Postgres their data
source under two names (`SandboxObjects`, `SandboxEngine`), for the console to offer in its Components tab. Not all are
described, and some are for one component only.

`alpha-bank` keeps its components in memory (`memory-store`): one changed from the console is back as it was once the
engine restarts, and the console says so. `venue-x` and the `venue-y` nodes keep theirs in YAML files (`file-store`),
one per component, in `target/components/venue-x` and `target/ha/venue-y-<n>/components`, so a change is still there
after a restart. The first start writes the files; delete the directory to go back to the components the sandbox
declares. `ha.sh start` alone does it for the nodes, and `mvn clean` for all. The files name `otlpUrl` and
`alertmanagerUrl` as placeholders, so these system properties still apply.

Every engine also has a message store in its classpath that none of them uses, `NoOpMessagesStore`, which drops the
messages. The console offers it all the same: add it from the Components tab, then have a session name it.

`alpha-bank`'s `venue-x.drop-copy` session has a secret application setting, `logon.password`, which nothing reads: the
console masks it, and does not copy it to a session started from that one.

Both sides of each connection are separate engines: switching `alpha-bank`'s `venue-x.trading` to its backup turns
it red, and logging a session out on one side shows the other side lose it.

## High availability

`venue-y` is a real group: three engines elected by primos with a witness, each process on its own so it can be
killed. Any of the three may lead, the others following it. `venue-y-1` and `venue-y-2` are the sync followers, which a
`SYNC` send waits for; `venue-y-3` is a disaster-recovery copy: it gets every message without any send waiting for
its acknowledgement, and a switchover goes to it only when picked. An election after a crash may too: put it in
maintenance on the console's HA page to keep it from leading.
The witness runs in Docker, the `ghcr.io/lolaf-org/primos-witness` image, configured from [`witness/`](witness).
`alpha-bank`'s initiators list the three nodes' addresses (`:7301`, `:7302`, `:7303`) for the same session, and only
the leader listens, so they log on to whichever leads.

| session | replication |
|---|---|
| `alpha-bank.trading` | `SYNC_APPLIED` |
| `alpha-bank.trading-2` | `SYNC_RECEIVED` |
| `alpha-bank.fixt-trading` | `ASYNC` |
| `alpha-bank.market-data`, the others | none: `market-data` resets its sequence numbers on logon instead |

The replicated sessions and `alpha-bank`'s side of them keep their sequence numbers across logons, so a failover shows
what it does to them. They accept a reset asked from the console.

```shell
cd staffix-admin-sandbox
./ha.sh status              # which node leads
./ha.sh stop leader -9      # a crash: a follower leads within seconds, the other follows it, the initiators log on
                            # to it, and its outgoing sequence numbers jump by 10 000, which alpha-bank gets as a gap fill
./ha.sh start 1             # the node killed (status names it): it follows, and is caught up by snapshot
./ha.sh stop leader         # a clean stop: a follower takes over at the same sequence numbers
./ha.sh stop witness        # nothing changes while the three nodes run
./ha.sh stop follower       # with the witness down, two of four voters are no majority: the leader drops its sessions
```

The replication between the nodes is encrypted, `REQUIRED` on both. `SANDBOX_HA_ENCRYPTION` (`required`, `preferred`
or `disabled`) sets a node's mode when it starts: restart the follower with `SANDBOX_HA_ENCRYPTION=disabled ./ha.sh
start 2` beside a `preferred` leader and the HA page shows the lane in clear, with the `ha-encryption` warning; beside a
`required` one the follower is refused.

Switchover (to the most caught up follower, or the one you pick), maintenance mode (not electable) and re-sync are on
the console's HA page. `ha.sh start` alone forgets the stores and elections under `target/ha`: `alpha-bank` keeps its
sequence numbers in memory, so restart it with the group,
as they would no longer agree. Logs and JVM crash reports are in `target/ha/logs`.
