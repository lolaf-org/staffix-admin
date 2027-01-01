# Screenshots

The console's main views, taken from the [sandbox](../staffix-admin-sandbox/README.md).

## Sessions

Every session of every engine, coloured by status, with counts, filters and search. A high availability pair shows
as one card. See [Sessions](sessions.md#overview).

![Sessions page: engines and groups with one box per session, coloured by status](images/sessions-overview.png)

## Session status and availability

A session's panel: its identity, sequence numbers and status over time, with its availability within session time,
above the session control buttons. See [Status tab](sessions.md#status-tab).

![A session's Status tab: session details, availability bar and percentage](images/session-status.png)

## Session settings

A session's settings in a form built from the engine's own schema. See [Settings tab](sessions.md#settings-tab).

![A session's Settings tab: the FIX session ID and General sections of the settings form](images/session-settings.png)

## Sending messages

Application messages injected into a session, one per line. See [Send message tab](sessions.md#send-message-tab).

![A session's Send message tab: messages, field separator and PossDup option](images/session-send.png)

## High availability

A pair of nodes as one card: each node's role and probes, its replication to each follower, and each session's
replication state. See [High availability](high-availability.md#high-availability-page).

![High availability page: leader and followers of a group, and its sessions' replication state](images/high-availability.png)

## Alerts

Every active alert of every engine, worst first, with its probe, message and runbook. See [Alerts](alerts.md).

![Alerts page: active alerts with level, engine, session, probe and message](images/alerts.png)

## Components

What an engine runs with, by kind, and how many sessions use each component. See [Components](components.md).

![Components page: an engine's components by kind, each with its type and how many sessions use it](images/components.png)

A component's guide, the sessions using it and its settings, changed while the engine runs.

![A message store's guide, the sessions using it, its Test button and its settings](images/component-settings.png)

Adding a component: a type from the engine's jars, and a form built from its schema. See
[Adding, changing and removing components](components.md#adding-changing-and-removing-components).

![Adding a message store: its type, its components store and its settings](images/component-add.png)

## Metrics

Message rates and latencies of an engine, a group or a session, read from the metrics backend. See
[Metrics](metrics.md).

![Metrics page: incoming and outgoing message rates by message type over the last 15 minutes](images/metrics.png)

## Logs

A session's FIX messages, searched by text, type and direction. See [Logs](logs-and-trace.md#logs).

![A session's Logs tab: FIX messages in and out, newest first](images/logs.png)

## Decoded message

A logged message decoded with its session's dictionary, field by field. See [Logs](logs-and-trace.md#logs).

![A NewOrderSingle decoded field by field](images/decoded-message.png)

## Order trace

An order followed by its ids across sessions, from request to fill. See
[Order trace](logs-and-trace.md#order-trace).

![Trace page: the orders and execution reports carrying one ClOrdID and its OrderID](images/order-trace.png)

## Connectors

The metrics and logs backends, and which engines read which. See [Connectors](connectors.md).

![Connectors page: connectors, global defaults and engines](images/connectors.png)
