# Components

The Components tab shows what an engine runs with: pick an engine to see its components by kind, each with its
instance id, its type and its settings. A component wrapping another, such as an asynchronous monitoring plugin, shows
both. The page is read only.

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

Every role can open the page. The console reads the components from the engine's HTTP admin API (staffix's
`GET components`), so an engine that does not answer shows an error instead.
