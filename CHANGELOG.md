# Changelog

All notable changes to this project are recorded here, in the format of
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/). This project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Each released version needs its own `## [x.y.z] - YYYY-MM-DD` heading here **before** the release is
cut: the release workflow refuses to run without one, and the GitHub Release for the tag is created
with that section as its body. Write it in the commit that precedes the release, together with the
matching `[x.y.z]:` link definition at the foot of the file.

There is deliberately no `[Unreleased]` section, which is where Keep a Changelog would collect notes
between releases. A section is written when the version it belongs to is being cut, so its heading
carries the right number and date the first time and the workflow's check has exactly one heading it
could mean.

## [0.9.2] - 2026-12-27

### Added

- **A Components page** shows what an engine runs with: its message stores, message loggers, messages pipelines, alerts
  publishers, session plugins and the rest, each with its settings, the sessions using it and staffix's advice for running
  it. Secrets are never shown. See [Components](docs/components.md).
- **Components are added, changed and removed from the console**, without restarting the engine, by users with the `WRITER`
  role. The forms are built from the engine's own description of each component, your own components included once they
  describe themselves with staffix's Maven plugin. When sessions use what you change, the console asks whether to restart
  them now or let each take the change when it next connects. Every change is audited, by the names of the settings changed
  and never their values.
- **A Test button tries a component before it is saved.** The engine connects to the database, the OTLP collector or the
  Alertmanager, or looks whether the directory can be written to, and the form shows what works or what failed. Nothing
  changes, and settings whose test failed can still be saved. Tests are audited, as changes are.
- **The components a session uses are changed from its settings too**: each one's own settings show in the session's form,
  and are edited in place.
- **Any session setting can be a placeholder**, such as `${env:NAME}`, whatever its type. The engine resolves it and keeps the
  placeholder in the session's settings. A plain value can take its place, except for a secret, and the form warns that the
  setting then no longer follows the environment variable or property.
- **A session's messages pipeline and alerts publisher are picked from those the engine has**, as its store and logger are.
- **A value out of its limits is flagged as you type it**, where the engine refused it at save.

### Changed

- **Engines must run staffix 0.9.3.** The console refuses an older one, which goes on announcing itself until it is
  upgraded. See [Connecting engines](docs/connecting-engines.md).
- **A setting read through a placeholder shows the placeholder**, not the value it resolves to.

### Fixed

- **A change that fails because the engine does not answer is audited.** A change of a session's settings was missing from the
  audit log when the console could not read the current ones first.
- **A duration keeps its unit while you type it.** Typing 605 seconds switched the field to minutes on the way.
- **What you are typing is kept when the engine stops answering.** The page showed the error in place of the form. It now shows
  it above.
- **The Metrics and Logs pages stay on the engine they opened on.** They moved to another one when it announced itself and came
  first in the list.
- **What you type while a session's settings are being saved is kept.** The end of the save used to discard it.
- **"Start from", when adding a session, says why it could not read the session chosen**, where it left the form as it was.
  Choosing two sessions quickly could also fill the form with the settings of the first.
- **A list or map with a default can be left empty**, such as the codes announced for cancel on disconnect. Emptying it brought
  the default back. A "None" box now tells the two apart.

## [0.9.1] - 2026-12-06

### Added

- **A probe that runs only while its session is logged in says so**, in the session's alerts tab. While the session
  is logged out, such a probe shows as "Suspended" rather than as normal with a last evaluation that no longer
  moves, or as not evaluated yet when the session has not logged in since the probe was added. This needs engines
  on staffix 0.9.2; an older engine's probes show as before.
- **The demo's application probes are suspended while their session is logged out**, as a staffix 0.9.2 engine's
  are, so the demo shows both kinds side by side.
- **Application counters are charted**, as a rate per second, from Prometheus, Elasticsearch and ClickHouse. staffix
  0.9.2 lets an application publish counters; the ClickHouse connector reads them from a new `sumTable` setting,
  `otel_metrics_sum` by default.
- **Alerts of an engine's own components, such as its high availability, are listed** on the alerts page and counted
  in the alert bell, named after the component instead of a session.
- **High availability.** Engines running as a staffix 0.9.2 leader and follower pair show as one card on the Sessions
  page, with the leader's sessions and a replication line on each. A session a failover would not protect turns purple.
- **A High availability page**: each pair's nodes, their followers and lag, every session's replication state,
  including writes pending or lost on a node, and the alerts of a follower's stores. It charts replication per node,
  across failovers.
- **High availability actions** for writers, confirmed and audited: switch over, take a node into maintenance, and
  re-sync one session or all of them.
- **Session changes on a high availability pair** are made on the leader and reach the follower with staffix 0.9.2. Settings
  not on the follower yet, or differing, show on the session and on the High availability page, and a follower's settings
  cannot be edited.
- **The High availability page shows whether the replication is encrypted**, with its cipher, on each follower line
  and on the follower's connection to its leader, and lists the message types a session leaves unencrypted. This
  needs the replication encryption of staffix 0.9.2; an engine without it reads as in clear.
- **The High availability page handles several followers**: each follower line says whether `SYNC` sends wait for it
  (sync) or not (a disaster-recovery copy), and how far it is behind another follower; a sync follower that is down is
  listed as not connected; switchover hands leadership to the most caught up sync follower unless you pick another
  follower, a disaster-recovery copy included, each one not ready saying why; the sessions table shows a session's
  quorum and, with several followers, its state on each one; the charts plot every node, not only the first two,
  follower lag and acknowledgement latency one line per follower,
  and each follower line says how long it took to catch up; and with the leader down, the card shows where each
  node stands, to choose which to promote. Picking the switchover's successor needs staffix 0.9.2.
- **The demo and the sandbox have high availability nodes**, the demo's pair playing a stalled follower, a snapshot,
  a clean handover and a failover, with a disaster-recovery copy beside them; the sandbox's three nodes elected with a
  witness, two sync followers and a disaster-recovery copy, the bank's initiators reaching whichever leads.
- **A health endpoint**, `/actuator/health`, answered without a login, for load balancers and container
  orchestrators.
- **Settings saved but not yet in use are marked** on the session's box, its status and its settings: a logged-on
  session whose settings were saved without a restart runs on its previous ones until it next connects.
- **Session times and time zone are picked rather than typed**: a session's start, end and sequence reset times
  with a time picker, its time zone from a searchable list.

### Changed

- **Engines must run staffix 0.9.2.** The console follows the admin API of staffix 0.9.2, which renamed the route
  listing the sessions' meters and the field telling a probe that runs only while its session is logged in; an
  engine on 0.9.1 no longer shows its application meters.
- **The sandbox's Alertmanager groups alerts by `source`**, the label staffix 0.9.2 puts the engine's id in (it was
  `engine`).
- **The order trace shows each message's ExecID** among its key fields, unless `console.yaml` sets its own.
- **Saving a logged-on session's settings asks whether to restart it now** or to let it take them when it next
  connects. Before, the session's own "Restart live session on update" setting decided, restarting it by default. A
  session that is not logged on takes them at once, without the question.
- **Removing a session always stops it**: if logged on, it is logged out and disconnected. The "Disconnect on remove"
  and "Restart live session on update" settings are gone, as in staffix 0.9.2.

### Fixed

- **An engine whose application publishes a counter no longer loses all its metrics in the console.** The console
  failed to read the engine's meters as soon as one was a counter; it now charts counters, and leaves out a kind
  of meter it does not know instead of failing.
- **A custom date range no longer resets while you pick it.** On metrics, logs and the other pages with a Custom
  period, a range being chosen was thrown away every few seconds, each time the page refreshed its data.
- **A yes/no setting with no default shows "Not set", "Yes" and "No"**, such as `resetSeqNumOnLogon` or a non-stop
  day's `initiatesReset`. Unset, it showed as off: `resetSeqNumOnLogon` looked like refusing the counterparty's reset
  when it follows it, and turning it on and off again saved a refusal; a non-stop day's reset time was refused on save
  for an initiator the form showed as off.

## [0.9.0] - 2026-10-15

First public release. The staffix admin console is a web console for [staffix](https://github.com/lolaf-org/staffix)
FIX engines: every session of every engine at a glance, controlled and configured from one place, with their metrics
and FIX logs read from the backends they already export to. It needs Java 21, or Docker, and engines on staffix 0.9.1
or later with its HTTP admin API.

### Added

- **Engines register themselves.** An engine with staffix's HTTP admin API announces itself to the console with an
  `ENGINE` user's credentials; there is nothing to declare by hand. An announcement that would take over a live
  engine is refused, and the console can be made to require HTTPS towards engines.
- **Sessions overview**: every session of every engine, coloured by status (logged in, outside session time, logged
  out by an operator, down within session time), with counts, filters and search.
- **Session control**: log on and off, set sequence numbers, send a sequence reset, switch an initiator to a backup.
- **Session settings**: edit a session's settings in a form built from the engine's own schema; add and remove
  acceptor sessions.
- **Send messages**: send application messages into a session, several at once, one per line.
- **Availability**: a session's status over time and its availability within session time.
- **Alerts**: the alerts each engine raises are shown on the sessions, in the session panel and on an alerts page,
  with how long they have lasted and a link to their runbook. An operator can clear one by hand.
- **Metrics**: message rates and latencies, round-trip time, clock offset, and the application's own timers and
  gauges, over a time range or followed live.
- **FIX logs**: search messages by text, type and direction over a time range or live, decode them with the session's
  dictionary, see the session's metrics around a message, and export results as CSV.
- **Order trace**: follow an order by any of its ids across sessions and engines, from request to fill and drop copy.
- **Backends**: metrics from Prometheus, Elasticsearch or ClickHouse, FIX logs from Loki, Elasticsearch or ClickHouse,
  as staffix exports them through OpenTelemetry. Connectors are declared from the UI, with credentials given as
  references to environment variables or files, or stored encrypted under a master key; they are never shown back.
- **Logins and audit**: operators log in through JAAS, as `READER` (views) or `WRITER` (also changes); every change,
  and every refused one, is written to an audit log.
- **Schemas for the YAML files.** `config/` ships the JSON schemas of `application.yml` and `console.yaml`, so an
  editor such as VS Code completes the settings and flags a misspelled name or a malformed value as you type.
- **Light, dark and system themes.**
- **A distribution and a Docker image.** `staffix-admin-0.9.0.tar.gz` on the GitHub Release, started with
  `bin/staffix-admin.sh`, and `ghcr.io/lolaf-org/staffix-admin:0.9.0`. Both ship an `admin` user (`WRITER`) and an
  `engine` user (`ENGINE`) whose password is their name: change them before anyone else can reach the console.
- **Plugins.** Connectors, credential reference schemes, the audit sink and the configuration store are jars dropped
  into `plugins/`. The interfaces they implement are on Maven Central, as `org.lolaf.staffix.admin:staffix-admin-*-spi`,
  with sources and javadoc.

[0.9.2]: https://github.com/lolaf-org/staffix-admin/releases/tag/v0.9.2
[0.9.1]: https://github.com/lolaf-org/staffix-admin/releases/tag/v0.9.1
[0.9.0]: https://github.com/lolaf-org/staffix-admin/releases/tag/v0.9.0
