# Running in production

What to settle before others can reach the console, and how to run it from then on: as a service, its logs, what to
back up, and upgrades.

## Before anyone else can reach it

- **Passwords.** The distribution's users, `admin` and `engine`, have their name as password: change both, or replace
  the users file with your own JAAS module. See [Installation](installation.md#the-distribution) and
  [Security](security.md#logins-and-roles).
- **The `ENGINE` password** lets whoever holds it announce an engine: keep it as secret as an operator's. See
  [Engine announcements](security.md#engine-announcements).
- **A master key**, if writers type credentials in the Connectors tab. Give it through the environment or a mounted
  file, not in `config/`, and back it up apart from `data/`: without it, those credentials must be typed again. See
  [Credentials](connectors.md#credentials).
- **HTTPS to the console**, served by the console or by a proxy in front of it: logins, session cookies and engine
  tokens cross this link. See [TLS](security.md#tls).
- **HTTPS to the engines**: engines served over HTTPS, the console trusting their certificates
  (`staffix.admin.engine-ssl-bundle`), and `staffix.admin.require-engine-tls: true` so a plain `http` engine is
  refused. Each call carries the engine's token.
- **The audit trail** goes to a log line by default: make sure those lines are kept, or
  [write a sink](plugins.md#writing-an-audit-sink). See [Logs](#logs).

## One instance

The console keeps the engines it knows, and its operators' logins, in memory. Run a single instance: behind a load
balancer, each instance would know only the engines whose announcements reached it, and a login would hold on one
instance only.

After a restart, operators log in again and each engine shows up at its next announcement (every 30 seconds by
default). Nothing else is lost: connectors and trace settings are in `console.yaml`.

## Running as a service

`bin/staffix-admin.sh` runs the console in the foreground, from the distribution's root, so a service manager can
supervise it. A systemd unit, with the master key and `JAVA_OPTS` in a file only the console's user can read:

```ini
[Unit]
Description=staffix admin console
After=network-online.target
Wants=network-online.target

[Service]
User=staffix-admin
EnvironmentFile=/etc/staffix-admin/env
ExecStart=/opt/staffix-admin/bin/staffix-admin.sh --staffix.admin.data-dir=/var/lib/staffix-admin
Restart=on-failure
# the JVM exits with 143 when systemd stops it
SuccessExitStatus=143

[Install]
WantedBy=multi-user.target
```

A data directory outside the distribution, as here, survives an [upgrade](#upgrading) untouched. The Docker image
needs none of this: see [Docker image](installation.md#docker-image).

## Logs

The console logs to standard output, which the systemd journal or Docker keeps. It is a Spring Boot application, so
its `logging.*` settings apply in `config/application.yml`: `logging.file.name` writes a file as well,
`logging.level.<logger>` sets a logger's level, and `logging.config` names a Logback configuration of your own.

Worth watching:

- **The audit trail**, on the `staffix.admin.audit` logger: INFO for a change or a component's test, WARN
  for one that was refused or failed. A Logback configuration can send that logger to a file of its own, kept as long as audit
  records must be.
- **Refused engine announcements**, as warnings saying why.
- **An audit sink that failed**, as an error: that entry is lost to that sink.

## Health checks

`GET /actuator/health` answers without a login: 200 and `{"status":"UP"}` while the console runs, 503 when one of
Spring Boot's own checks fails, such as a nearly full disk. It says nothing of the engines or the backends. On
Kubernetes, Spring Boot also serves `/actuator/health/liveness` and `/actuator/health/readiness`.

No other Actuator endpoint is exposed. Spring Boot's `management.*` settings apply, such as `management.server.port`
to serve the endpoint on a port of its own.

## What to back up

| What | Why |
|---|---|
| `console.yaml`, in the data directory | The connectors and trace settings |
| `config/` | `application.yml`, `jaas.conf`, the users file |
| The master key, kept apart | Decrypts the credentials stored in `console.yaml` |

The engines need no backup on the console's side: they announce themselves again.

## Upgrading

Unpack the new release beside the old one. Copy over the files of `config/` you changed (`application.yml`,
`jaas.conf`, the users file), keeping the new release's `*.schema.json`, and your own plugins into its `plugins/`.
Point it at the same data directory, then stop the old console and start the new one. Read the release's
[changelog](https://github.com/lolaf-org/staffix-admin/blob/main/CHANGELOG.md) first: its Changed section says what
an upgrade needs, such as a newer staffix on the engines.

With Docker, run the new image's tag with the same `/data` volume and `config/` mount, after comparing your
`config/` with the new image's.
