# Components

![Components page: an engine's components by kind, each with its type and how many sessions use it](images/components.png)

The Components tab shows what an engine runs with: pick an engine to see its components by kind, each with its
instance id, its type and its settings. A component wrapping another, such as an asynchronous monitoring plugin, shows
both.

The page has two sections:

- **Editable while the engine runs**: the message stores, messages loggers, messages pipelines, alerts publishers and
  session plugins, which [writers change here](#adding-changing-and-removing-components).
- **Set when the engine is built**: the other kinds, tagged `read-only`. Change them in the application, then restart it.

A message store, messages logger, messages pipeline, alerts publisher or session plugin also shows:

- What uses it: the sessions whose settings choose it, by name or by default, each a link to the session, and high
  availability.
- What it is, with staffix's guide to it: advice for production, how it behaves, what to do when something is wrong, and
  the JVM options it needs. A component of your own has a guide once it describes itself with staffix's Maven plugin.
- The components store holding it, and whether that store keeps a change when the engine restarts. The stores themselves
  are listed last, each with where it saves changes: its directory, or its data source and table prefix.

How the settings read:

- Settings are laid out as in the [settings of a session](sessions.md#settings-tab): point at the "?" beside a label for
  the setting's name in staffix and what it does. A component that does not describe itself shows its settings without
  descriptions. A setting left at its default shows that default.
- A secret shows as `Stored` when it is set and `Not set` when it is not. The engine never sends its value.
- A setting read from elsewhere through a `${...}` placeholder, such as an environment variable, shows the placeholder,
  not the value it resolves to.
- A value set in code, such as an idle strategy, shows as the name of its class.
- A session names the components it uses by instance id, in its [settings](sessions.md).

## Adding, changing and removing components

Writers change the message stores, messages loggers, messages pipelines, alerts publishers and session plugins of a
running engine. The other kinds are set when it is built.

![Adding a message store: its type, its components store and its settings](images/component-add.png)

- **Add** picks a type among those in the engine's jars, then its settings in a form built from the engine's own schema,
  and the components store to keep it in. Sessions can then name it in their [settings](sessions.md#settings-tab).
- **Change** a component's settings where they are shown, then **Save**: the engine replaces the component under the same
  instance id. When sessions use it, the console asks whether to restart them now (each is logged out and disconnected,
  then reconnects) or to let each move to it when it next connects. For a component of another type, add one and have
  the sessions name it.
- **Test**, beside **Add** and **Save**, has the engine try the settings in the form and changes nothing: it connects to the
  database and looks for the store's tables, sends an empty export to the OTLP collector or an empty list of alerts to the
  Alertmanager. The engine makes the attempt from its own machine, with the
  secrets it has stored, and gives up after a few seconds. A test is never required, and settings whose test failed can
  still be saved. A component with nothing to connect to only has its settings checked, such as whether a
  directory can be written to.
- Having a message store keep its messages in another place, such as another directory, loses the stored messages and sequence numbers
  of its sessions. The engine refuses it until that loss is accepted, where it asks about the restart.
- **Remove** is for a component no session names. An engine keeps at least one message store.
- What high availability uses can be neither changed nor removed, and is tagged `read-only` too.
- On a [high availability](high-availability.md) pair, each node has its own components: make the change on every node.
- A setting naming an object of the engine's application, such as a data source, offers those the application
  registers, with [the description it gives them](https://staffix.lolaf.org/getting-started/#objects-of-your-application). One
  registered for other components only is not offered, and the engine refuses it. With none to offer, the setting says so, and
  how the application can provide one. Any setting can hold a placeholder such as `${env:NAME}` or `${sysprop:NAME}`, with the
  [same rules](sessions.md#settings-tab) as in a session's settings.
- A stored secret stays hidden, and is kept unless another is typed. Inside a list, such as the loggers of a demux
  logger, it must be typed again at each change.
- A component of your own can be added and edited once it
  [describes itself](https://staffix.lolaf.org/writing-components/#describing-it-for-tools) with staffix's Maven plugin.
- Every change and every test is audited by the names of the settings it changed, never their values.

Every role can open the page. The console reads the components from the engine's HTTP admin API (staffix's
`GET components`), so an engine that does not answer shows an error instead.
