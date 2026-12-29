# Sessions

![Sessions page: engines and groups with one box per session, coloured by status](images/sessions-overview.png)

## Overview

The Sessions page shows every announced engine, its groups and one box per FIX session, coloured by the status the
engine reports:

| Colour | Status |
|---|---|
| Green | Logged in |
| Yellow | Logged out, outside session time |
| Orange | Logged out by an operator (inside or outside session time) |
| Red | Logged out within session time: the one worth an alert |

The counts per status filter the page, as do a search on group, session, instance or comp id, and an engine picker.
The URL keeps the filters, so you can share them. A session box opens the session's panel. An engine silent for
longer than `staffix.admin.engine-heartbeat-timeout` shows unreachable.

### High availability pairs

A [high availability](high-availability.md) pair with a name is one card, headed by its name and its nodes' roles,
showing the leader's sessions. Without a leader it shows what a node last knew, with a warning. The engine picker shows
the whole pair when either node is picked, and **Acceptor session** adds the session to the leader.

Each session box has a `Replication:` line. A session logged in whose follower would not protect it (refused, catching
up, follower down, writes pending or lost) turns purple, and the card's header counts them; a session that is down
keeps its status colour. A session configured not to replicate reads `off` and is no problem.

A follower runs no session: the Status and Send message tabs are disabled on a node that does not lead, and say why.

## Status tab

The session's identity, desired state and sequence numbers, and its controls (writers only):

- **Log on** and **Log out**. A session logged out by an operator stays out until logged on again.
- **Set seq nums**: the next incoming and outgoing sequence numbers.
- **Sequence reset**: in session (Logon with ResetSeqNumFlag=Y over the live connection), logout then logon with reset
  (initiators only), or local only, which breaks the session unless the peer does the same. When the peer refuses each
  logon with "MsgSeqNum too low", use logout then logon: the next logon carries the reset.
- **Configs** of an initiator with backups: switch to another target; the selected one is logged out first.
- **Remove session**, for an acceptor session kept in a session settings store. It stops the session: if logged on,
  it is logged out and disconnected.

### Availability

The session's status over a period as a band, from the `session.logon.status` gauge its monitoring plugin exports:
logged in, logged out within session time, by an operator, outside session time, or no data. The availability is the
time logged in over the time it was meant to be (logged in or logged out within session time): an operator logout and
missing data do not count against it. Session time is as the engine evaluated it then, so a schedule changed since
does not alter the past.

Each step of the band is a whole number of the engine's exports, and its shares count every sample in it, so an
outage shorter than the step still shows. A session without a monitoring plugin has no availability. An engine
that shuts down reports its sessions logged out by an operator. The band ends at the last status the backend has
stored: steps of the last 30 seconds without data are left out, as the backend may not have stored them yet, so a
crashed engine shows as no data after 30 seconds. Some backends keep returning a stopped or crashed engine's last
status for a while longer: see [Backends](backends.md).

## Settings tab

The session's settings as the engine stores them, in a form built from the engine's own session settings schema.
Each field's tooltip says what it does and gives its name in session files and the API. An unset field shows the
default the engine applies.

Writers edit and save them. A session that is not logged on takes them at once. For a logged-on one, the console asks
whether to restart it now (it is logged out and disconnected, then reconnects) or to let it take them when it next
connects. Until then the session's box, its status and this tab say it runs on its previous settings. Changing a
session's id always restarts it.

- A value the schema refuses, such as one out of bounds, is flagged under its field as it is typed.
- The factory, application, store, logger, messages pipeline, alerts publisher and plugins are picked from what the engine has. A value
  it does not know is shown and flagged, and the engine refuses it at save. The messages pipeline is what stores
  and logs the session's messages, on the session's own thread or
  [off it](https://staffix.lolaf.org/stores-and-loggers/#taking-io-off-the-session-thread).
- Application settings the session's application declares are listed with their descriptions. A secret one is typed
  blind, and left empty keeps its value; the bin beside it removes the value. Certificates stay as the engine's files configure them.
- Any setting can be read from elsewhere through a placeholder such as `${env:NAME}` or `${sysprop:NAME}`: type it in a text field, or
  point at a field of another type and use the "Use a placeholder" button that shows above it. The field then shows the
  placeholder, not the value it resolves to. Replace it by another placeholder or by a plain value, or clear it to go
  back to the default: the form then warns that the setting no longer follows the environment variable or property. A
  value equal to what the placeholder resolves to is no change, and keeps it. The engine refuses a plain value for a
  secret, which its store would save in clear. A secret whose placeholder has a default stays hidden, as the default may
  be the secret.
- A store backed by files keeps the change. One held in memory loses it when the engine restarts, as the tab says.
- Every change is audited by the names of the fields it changed, never their values.

### Adding and removing sessions

Writers add acceptor sessions from an engine's card ("Acceptor session"), blank or starting from another acceptor
session's settings, into one of the engine's session settings stores, and remove them from their Status tab. An
initiator's sessions are the targets it was built with: the console neither adds nor removes them, nor changes their
identity.

## Alerts tab

The session's probes and their alerts: see [Alerts](alerts.md#a-sessions-alerts-tab).

## Send message tab

Writers send application messages through the session, one per line (`35=D|11=ORDER-1|55=AAPL|...`), in order. The
first message the engine refuses stops the rest, and the error names it. The field separator is `|` or another
character of your choice; PossDup sends them as possible duplicates. **Decode** shows the message under the cursor
with the session's dictionary before sending it.

## Metrics and Logs tabs

The session's own [metrics](metrics.md) and [logs](logs-and-trace.md), read from the backends of its monitoring
plugin and messages logger.
