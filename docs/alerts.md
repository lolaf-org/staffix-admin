# Alerts

An engine watches its sessions with probes: checks it evaluates at an interval, each raising an alert when what it
watches goes wrong, such as a session down within session time. The console shows the alerts the engines raise, and
raises none itself. Which probes run and when they fire is set in the engines: see staffix's
[alerting guide](https://staffix.lolaf.org/alerting/).

An alert has a level, `Warning`, `Major` or `Critical`, a message, and how long it has lasted (the moment it was
raised on hover). A probe with a runbook links it from each of its alerts. Lists show the worst level first, then the
oldest alert.

## Where alerts show

- **Alerts tab**, in the menu bar: counts every ongoing alert of every engine.
- **Session boxes** on the Sessions page carry a bell coloured by the session's worst level, with the number of
  alerts when there are two or more. The box's tooltip lists them. Each group shows a bell for its sessions.
- **Engine cards** show one bell per level, counting the sessions in alert at that worst level: a click shows only
  those sessions, a second click shows them all again. The "With or without alerts" filter does the same across
  engines.

When an engine does not answer, its alerts are unknown rather than absent: its card shows "alerts unknown" in place of
the bells, its sessions are greyed out at their last known state, and the Alerts tab adds a `?`.

## Alerts page

![Alerts page: active alerts with level, engine, session, probe and message](images/alerts.png)

Every ongoing alert of every engine in one table: its level, engine, session or component, probe and runbook, message
and how long it has lasted. A row opens the session's panel on its Alerts tab. An engine that does not answer is named
above the table.

An alert of an engine component, such as its high availability, belongs to no session: it is named after the
component. A row of the `ha` component opens the [High availability](high-availability.md#alerts) page, as does the
alert of a session a follower stores but does not run.

## A session's Alerts tab

Every probe of the session, those in alert first: its state, its message and since when, how often it is evaluated
and, when it repeats an ongoing alert, how often. On hover, the probe's name gives its description and the interval
its last evaluation.

A probe in no alert reads `Normal`, or `Not evaluated yet`. A probe that runs only while its session is logged in reads
`Suspended` while the session is logged out: its last evaluation predates the logout. This needs engines on staffix
0.9.2; an older engine shows such a probe as normal.

## Clearing an alert

Writers can clear an alert by hand, from the Alerts page or the session's Alerts tab. Whether the engine accepts
depends on the probe: an alert raised from application code clears, while one from a condition the engine checks
again at each evaluation is refused, and the console reports why. A follower's store alert has no Clear, as the
engine cannot clear an alert of a session it does not run. Every clear, accepted or refused, is
[audited](security.md#audit-trail).
