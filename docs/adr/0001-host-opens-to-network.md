# The host hosts the shared home in their Sweet Home 3D

For small projects of 2–5 people, the person who owns the `.sh3d` "opens it to the network" from their Sweet Home 3D (like "Open to LAN" in Minecraft): the host's plugin embeds the server, and guests connect to it by address on the local network. No central server: the file stays with its owner, nothing to deploy or maintain.

## Considered Options

- Self-hosted central server (Docker on a homelab) that is authoritative and persists the homes: rejected, infrastructure to maintain and duplicated persistence of the `.sh3d` for occasional use.

## Consequences

- The session stops when the host leaves; no host migration.
- Local network only; remote access goes through a mesh VPN (Tailscale or equivalent), outside the product.
- Persistence is the host's `.sh3d`, saved normally by the host.
