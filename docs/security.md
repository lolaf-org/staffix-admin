# Security

## Logins and roles

Operators log in against JAAS. Point `staffix.admin.security.jaas-config` at a JAAS configuration whose login
context is `staffix-admin` (or use the JVM's `-Djava.security.auth.login.config`). The distribution's
`config/jaas.conf` reads `config/users.properties`. To log in against your directory, replace that module with your
own, such as an LDAP one.

| Role | |
|---|---|
| `READER` | Sees everything |
| `WRITER` | Also changes: session control, settings, sending messages, components, connectors, high availability, clearing alerts (implies `READER`) |
| `ENGINE` | Only announces engines; cannot open the UI |

Besides the login itself, the console serves without a login only its UI's files, the
[health endpoint](production.md#health-checks) and the API description at `/v3/api-docs`, which lists the routes and
their fields but no data.

Map your JAAS principals to roles with `staffix.admin.security.role-mappings`, by the principal's name. Which
principals a login module gives, and how it names them, depends on the module: a group may be `fix-ops` or a full DN
such as `cn=fix-ops,ou=groups,dc=example,dc=org`. Spring Boot drops any character of a key other than letters, digits,
`-` and `.` unless the key is in brackets, so quote such a name as `"[...]"`:

```yaml
staffix:
  admin:
    security:
      jaas-config: file:/etc/staffix-admin/jaas.conf
      role-mappings:
        fix-ops: [WRITER]
        "[cn=fix-support,ou=groups,dc=example,dc=org]": [READER]
```

## Engine announcements

Engines announce themselves with an `ENGINE` user's credentials and a bearer token, which the console then calls them
with. An engine already registered may announce another URL or token. The console accepts it only if the engine
answers there with that token and, when its URL changed, no longer answers at the old one. So an `ENGINE` user cannot
point a live engine's operations at another server, while an engine restarted with a new token, or moved, is taken at
once. An engine id never seen, or one whose engine is down, is accepted as announced: keep the `ENGINE` password as
secret as an operator's.

The browser only ever talks to the console: engine URLs and tokens never reach it.

## Audit trail

Every state-changing action, and every refused one, is an audit entry: when, who, what, the outcome and why it failed,
and the engine, group and session when it is a session's. So is every [test of a component](components.md), which changes
nothing but may have the engine send the component's secrets to the address tried. An entry never holds a secret: a change
of settings, of a component or of a connector names what changed, not the values. The distribution's
`staffix-admin-audit-log` plugin logs each entry on the `staffix.admin.audit` logger (INFO when it succeeded, WARN when it
failed), so the trail is as durable as your logging. To keep it elsewhere (a database, a SIEM), [write a sink](plugins.md#writing-an-audit-sink).

## TLS

Two links carry credentials: browsers and engines to the console (logins, session cookies, engine announcements
with their tokens), and the console to the engines (each engine's bearer token, on every call).

The console serves HTTPS with a Spring Boot SSL bundle. Behind a proxy that terminates TLS, let it trust the proxy's
forwarded headers instead, so it knows requests came in over HTTPS and marks its session cookie secure:

```yaml
spring:
  ssl:
    bundle:
      pem:
        console:
          keystore:
            certificate: file:/etc/staffix-admin/tls/console.crt
            private-key: file:/etc/staffix-admin/tls/console.key
        engines:
          truststore:
            certificate: file:/etc/staffix-admin/tls/engines-ca.crt
server:
  port: 8443
  ssl:
    bundle: console
  # behind a proxy, instead of server.ssl:
  # forward-headers-strategy: native
staffix:
  admin:
    engine-ssl-bundle: engines
    require-engine-tls: true
```

`staffix.admin.engine-ssl-bundle` and `staffix.admin.require-engine-tls` are described in
[Configuration](configuration.md#console). An engine refused for a plain `http` URL is answered 400 and logged.
`require-engine-tls` is off by default only so the demo and a local setup work without certificates.

On the engine side, staffix's
[HTTP admin connector](https://staffix.lolaf.org/runtime-administration/#http-for-the-staffix-admin-console) serves
HTTPS with `sslContext` (Spring Boot `staffix.admin-api-http.ssl-bundle`). It trusts an HTTPS console with its
announcement's `sslContext` (`staffix.admin-api-http.announce-ssl-bundle`), else with the JVM's default truststore.
Client certificates are not supported yet.
