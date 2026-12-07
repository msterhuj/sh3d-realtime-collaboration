# Contents are filtered at the sender and at the host; a refusal at a guest ends their session

The checks on received contents (DOCTYPE, references outside the transfer unit, resource bounds) are deterministic: they rely on fixed bounds, and all participants have the same plugin version. Only the sender and the host filter:
- the sender checks before sending and undoes its own addition if it fails;
- the host checks guests' contents as well as its whole home before opening it to the network, and keeps a single budget for the shared home;
- a content refused by the host leads to a refusal of every operation that uses it.

A guest also checks everything it receives, for safety. But if it refuses a content, the host is modified or the environment differs. It then leaves the session instead of showing a placeholder.

Why: a guest has no right to refuse an operation, since the host's order is authoritative ([ADR 0002](0002-host-orders-last-write-wins.md)). Filtering upstream guarantees that an honest host only sends contents that every guest accepts. No participant therefore ever sees a degraded object.

## Considered Options

- Placeholder at the guest (box, piece of furniture without a model): rejected. The fingerprint would have to pretend to have the announced SHA-1, the local copy would save the box, and subsequent writes would target a wrong object.
- Opening to the network a home that contains a faulty content, removing or replacing it at the guests: rejected for the same divergence. Opening is refused, with the list of objects at fault.
- Per-guest budget at the host: rejected. A guest arriving mid-session could refuse a content the host accepted, and 5 guests could push the host's memory up to 5 GiB.

## Consequences

- The host only applies an operation that uses a content once that content is validated, and a guest only applies a batch once the contents it uses are validated. Changes wait for the transfer to finish.
- A vandal can exhaust the home's budget for everyone. The answer is to exclude a participant.
