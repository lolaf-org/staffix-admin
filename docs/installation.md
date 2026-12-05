# Installation

## The distribution

The console needs Java 21 or later. Download the archive of a release from the
[releases page](https://github.com/lolaf-org/staffix-admin/releases) and unpack it:

```shell
VERSION=${staffix-admin.version}
curl -LO https://github.com/lolaf-org/staffix-admin/releases/download/v$VERSION/staffix-admin-$VERSION.tar.gz
tar xzf staffix-admin-$VERSION.tar.gz
cd staffix-admin
```

| Path | Content |
|---|---|
| `bin/staffix-admin.sh` | Starts the console from the distribution's root, with `JAVA_OPTS` and the `java` of `JAVA_HOME` when set |
| `staffix-admin.jar` | The console, with the UI inside |
| `plugins/` | The YAML store, the audit log, and the Prometheus, Loki, Elasticsearch and ClickHouse connectors: see [Plugins](plugins.md) |
| `config/` | `application.yml`, `jaas.conf`, `users.properties`, and the schemas an editor checks the YAML files with: see [Editing the YAML files](configuration.md#editing-the-yaml-files) |

`users.properties` ships two users whose password is their name: `admin`, with the `WRITER` role, for the UI, and
`engine`, with the `ENGINE` role, for engines to announce themselves. A `reader` with the `READER` role is there,
commented out. [Logins and roles](security.md#logins-and-roles) says what each role allows.

Change both passwords before anyone else can reach the console. Hash the new password, put the hash in place of the
old one, then start the console:

```shell
java -Dloader.main=org.lolaf.staffix.admin.server.security.jaas.PasswordHasher -jar staffix-admin.jar 'secret'
# replace admin's password in config/users.properties with that hash: admin = {bcrypt}..., WRITER
bin/staffix-admin.sh
```

Open http://localhost:8080. Every setting is listed in [Configuration](configuration.md). To log in against your own
directory instead of the users file, see [Security](security.md). The connectors you declare are kept in
`data/console.yaml`: see [console.yaml](connectors.md#consoleyaml).

## Connecting engines

Engines appear once they announce themselves through staffix's HTTP admin API, and their metrics and logs once
they export them to a backend the console reads: see [Connecting engines](connecting-engines.md).

## Docker image

Each release is also an image, `ghcr.io/lolaf-org/staffix-admin:<version>` (and `:latest`), running the distribution
as a non-root user:

```shell
docker run -p 8080:8080 \
    -v /etc/staffix-admin:/opt/staffix-admin/config:ro \
    -v staffix-admin-data:/data \
    -e STAFFIX_ADMIN_SECRETS_MASTERKEY=... \
    ghcr.io/lolaf-org/staffix-admin:${staffix-admin.version}
```

- The image's `config/` is the distribution's, with the same `admin` and `engine` users. Mount your own in its
  place, starting from the archive's `config/`: `application.yml`, `jaas.conf`, your users file or JAAS module, and
  the two `*.schema.json` if you edit the YAML files.
- `/data` is the data directory: `console.yaml` lives there, so keep it on a volume.
- `JAVA_OPTS` passes JVM options; any setting can also come from the environment
  (`staffix.admin.engine-request-timeout` as `STAFFIX_ADMIN_ENGINEREQUESTTIMEOUT`).
- Plugins of your own: build on the image, see [Plugins](plugins.md#in-the-docker-image).
- The console serves plain HTTP until told otherwise: see [TLS](security.md#tls).

To hash a password for your users file, use the image itself:

```shell
docker run --rm --entrypoint java ghcr.io/lolaf-org/staffix-admin:${staffix-admin.version} \
    -Dloader.main=org.lolaf.staffix.admin.server.security.jaas.PasswordHasher -jar staffix-admin.jar 'secret'
```

Before others can reach the console, go through [Running in production](production.md).
