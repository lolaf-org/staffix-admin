# Components

The Components tab shows what an engine is built with: pick an engine to see its components by kind, each with its
instance id, its type and its settings. A component wrapping another, such as an asynchronous monitoring plugin, shows
both.

The page is read only. An engine's components are set when it is built, by its code or its configuration.

- Settings keep the names they have in staffix, so they can be looked up in its documentation. A setting left at its
  default shows that default.
- A secret shows as `secret` when it is set and `not set` when it is not. The engine never sends its value.
- A setting read from elsewhere through a `${...}` placeholder, such as an environment variable, shows the placeholder,
  not the value it resolves to.
- A value set in code, such as an idle strategy, shows as the name of its class.
- A session names the components it uses by instance id, in its [settings](sessions.md).

Every role can open the page. The console reads the components from the engine's HTTP admin API (staffix's
`GET components`), so an engine that does not answer shows an error instead.

An engine on a staffix version older than 0.9.3 lists only its messages loggers and session plugins.
