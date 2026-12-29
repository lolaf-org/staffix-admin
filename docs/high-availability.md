# High availability

staffix can run an engine as a pair of nodes: an elected leader runs the FIX sessions, and a follower keeps a copy of
their stores, ready to take over. The console shows the pair as one. It needs no setup of its own: every engine with
high availability appears here through the HTTP admin API it already uses. To configure a pair, see staffix's
[high availability guide](https://staffix.lolaf.org/high-availability/).

## HA groups

Nodes form a group when they report the same pair name: `ReplicationHaSettings.pairName`, or else the name the
leader election gives, such as `applicationName` with primos, the election staffix runs. A group is a pair, or a
leader with several followers, such as a standby and a disaster-recovery copy. A node without a name is shown alone,
with a hint to set one. Give each group its own name: two pairs with the same name show as one group of four.

A node that stops answering stays in its group, shown as not answering. The console keeps the groups in memory only,
so after a console restart such a node shows in no group until it answers again.

## High availability page

![High availability page: leader and followers of a group, and its sessions' replication state](images/high-availability.png)

The High availability tab has one card per group; the group's name on the Sessions page opens it too. Each node
shows its role, its node id and its epoch (the election's term, which grows at each election). It also shows whether
its leadership can be proven, when it took its role and whether it can lead.

A leader may split its sessions over several lanes (staffix's `replicationLanes`), each with its own connection to
each follower and its own replication log.

- A **leader** has a line per follower, or per follower and lane. The line says whether the follower is in sync,
  catching up by snapshot, not in sync or not connected, and how much is still unsent. Once in sync, it says how long
  the last catch-up took, after connecting, a re-sync or an added session: a failover to that follower during the
  catch-up would have lost writes. A follower that has not applied a write for more than 3 seconds reads as stalled,
  even when its last acknowledgement said in sync. A follower dropped as too slow is listed with the time it may
  reconnect.
- With **several followers**, each line is tagged **sync** or **async (DR)**. A sync follower is one that staffix's
  `syncFollowers` names: `SYNC` sends wait for it. An async one is a disaster-recovery copy: a failover to it may lose
  what the sync followers acknowledged. A follower behind another on the same lane says by how much, in KiB of the
  replication log. Any other node of the group with no connection is listed as not connected, in red for a sync
  follower.
- A **follower** shows its connection to the leader: in sync, catching up or not connected.
- A connected line says whether the replication is **encrypted**, with its cipher on hover, or **in clear**. A
  follower with several lanes reads encrypted only once every lane is.
- Each node lists its `ha` probes. A follower also lists its stores' alerts, as it has no session page to show them
  on.

With no leader, the card says so: the sessions are down until a node is elected. The card then shows where each node
stands on each lane against a sync follower: level, ahead or behind by how many KiB, or not comparable when they hold
writes from different leaderships. Use it to choose which node to promote by hand: a disaster-recovery copy behind the
standby lacks what that gap holds. Keep a disaster-recovery copy in maintenance, or an election after a crash may
promote it short of some writes. End its maintenance to switch over to it.

### Sessions

The table lists the group's sessions with:

- their replication mode, with its quorum when the session waits for only some of the sync followers;
- their replication state;
- the sends that went out without the followers' acknowledgement, in red when the last one did;
- an Unencrypted column, when a session leaves some message types unencrypted on an encrypted replication (staffix's
  `unencryptedMessageTypes`).

With several followers, the state is one tag per follower, a disaster-recovery copy marked `(DR)`. The Sessions page
shows every sync follower's state, as a failover may go to any of them, naming together those in the same state. It
shows a disaster-recovery copy's state only when it needs attention. A session's state is one of:

| State | Meaning |
|---|---|
| off | Configured not to replicate (mode `NONE`), by choice |
| in sync | The follower holds what the leader wrote |
| handed over | Handed over cleanly, ready for the follower to take over |
| catching up | The follower is not in sync yet |
| refused (reason) | The follower will not replicate it, for example a storage shared with the leader |
| not started | The follower has not started replicating it |
| follower down | The follower does not answer |
| unavailable | The node shown does not answer |

Three notes may follow the state:

- `N writes pending`: the follower's store is more than 1,000 writes behind what it acknowledged, as a slow store
  behind staffix's async messages pipeline can be. A takeover has to wait for them.
- `N writes lost on <node>`: a node's store failed to write some messages. A lost message costs a gap fill if it is
  asked for again. Clearing the `messages-lost` alert acknowledges the count.
- `settings not on the follower yet` or `settings differ on the follower`: the follower's session settings differ from
  the leader's. The follower's card lists the differences, sessions only it has included, as a failover runs that
  node's own settings.

### Changing sessions

Add, change and remove sessions on the leader: the console disables these on a follower and says why. A replicated
settings store passes the change to the follower, without the console waiting for it. A memory store is only
compared, so its differences stay listed.

### Actions

Writers only, each confirmed and [audited](security.md):

- **Switchover**, on the leader: its sessions log out and log on from a follower, without the sequence number jump of
  a failover. It needs a follower in sync and a leader election able to hand leadership over. The confirmation lists
  every follower with the most caught up sync follower picked, and you can pick another, a disaster-recovery copy
  included: it loses no write, as it is sent every one first. The engine is asked for the follower picked. A follower
  not connected, catching up or in maintenance is listed but cannot be picked. When the follower's store is too far
  behind, it is not in sync or the election will not let it lead, the engine refuses, and the console says why.
- **Maintenance** and **End maintenance**, on any node whose election supports it: the node stops or resumes standing
  for election. On a leader, maintenance switches over first and fails if that does.
- **Re-sync all** on the leader, or **Re-sync** on one session of the table: copies the session again by snapshot.
  The session is not protected meanwhile, and the copy matches the leader, including what the leader's store lost.

### Replication charts

See [Metrics](metrics.md#high-availability).

## Alerts

The engine's `ha` probes and each session's `ha-replication` probe are listed with the other [alerts](alerts.md).
Among them, `ha-encryption` is raised by a node that prefers encryption but replicates in clear. An `ha` alert, or an
alert from a follower's store, opens the High availability page. The engine refuses to clear its `ha` probes. They
reach the console only when the engine sets `alertsPublisherInstanceId`: see staffix's
[alerting guide](https://staffix.lolaf.org/alerting/#the-engines-own-components).

## Demo

The [demo](../README.md#demo) has a pair, `geneva-gateway` (`geneva-a` and `geneva-b`), whose two minute script plays
a stalled follower, a snapshot, a clean handover and a failover. A third node, `geneva-dr`, is a disaster-recovery copy
in maintenance, a little behind the standby: during the failover, the card shows where each node stands. The actions
work, one session is refused and one is not replicated. The pair replicates encrypted, and its `acme.quotes` session
leaves its quotes (`35=S`) unencrypted.
