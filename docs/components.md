# Components

The Components tab shows what an engine runs with: pick an engine to see its components by kind, each with its
instance id, its type and its settings. A component wrapping another, such as an asynchronous monitoring plugin, shows
both.

A message store, messages logger, messages pipeline, alerts publisher or session plugin also shows:

- What uses it: the sessions whose settings choose it, by name or by default, each a link to the session, and high
  availability.
- What it is, with staffix's guide to it: advice for production, how it behaves, what to do when something is wrong, and
  the JVM options it needs. A component of your own has a guide once it describes itself with staffix's Maven plugin.
- The components store holding it, and whether that store keeps a change when the engine restarts.

- Settings keep the names they have in staffix, so they can be looked up in its documentation. A setting left at its
  default shows that default.
- A secret shows as `secret` when it is set and `not set` when it is not. The engine never sends its value.
- A setting read from elsewhere through a `${...}` placeholder, such as an environment variable, shows the placeholder,
  not the value it resolves to.
- A value set in code, such as an idle strategy, shows as the name of its class.
- A session names the components it uses by instance id, in its [settings](sessions.md).

## Adding, changing and removing components

Writers change the message stores, messages loggers, messages pipelines, alerts publishers and session plugins of a
running engine. The other kinds are set when it is built.

- **Add** picks a type among those in the engine's jars, then its settings in a form built from the engine's own schema,
  and the components store to keep it in. Sessions can then name it in their [settings](sessions.md#settings-tab).
- **Edit** replaces a component under the same instance id. Any but a session plugin can change type, such as a file
  message store becoming a database one. When sessions use it, the console asks whether to restart them now (each is
  logged out and disconnected, then reconnects) or to let each move to it when it next connects.
- Replacing a message store by one that does not store in the same place loses the stored messages and sequence numbers
  of its sessions. The engine refuses it until that loss is accepted, in the same dialog.
- **Remove** is for a component no session names. An engine keeps at least one message store.
- What high availability uses can be neither changed nor removed.
- On a [high availability](high-availability.md) pair, each node has its own components: make the change on every node.
- A setting naming an object of the engine's application, such as a data source, offers the names the application
  registers. Any setting can hold a placeholder such as `${env:NAME}`, as in a session's settings.
- A stored secret stays hidden, and is kept unless another is typed. Inside a list, such as the loggers of a demux
  logger, it must be typed again at each change.
- A component of your own can be added and edited once it
  [describes itself](https://staffix.lolaf.org/writing-components/#describing-it-for-tools) with staffix's Maven plugin.
- Every change is audited by the names of the settings it changed, never their values.

Every role can open the page. The console reads the components from the engine's HTTP admin API (staffix's
`GET components`), so an engine that does not answer shows an error instead.
