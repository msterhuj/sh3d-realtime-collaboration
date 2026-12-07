# RealTimeCollaboration

English | [Français](README.fr.md)

Sweet Home 3D plug-in to edit the same plan with several people at the same time, each from their own Sweet Home 3D. A piece of furniture one participant drags moves for the others during the gesture.

No server to install: the participant who owns the `.sh3d` (the **host**) opens their home to the network, and the others (the **guests**) join it.

## Requirements

- Sweet Home 3D 7.5 or 7.6.1, Java 8 or later. The Mac App Store version is not supported.
- All participants use the same plug-in version. A different plug-in version or Sweet Home 3D file format is refused on connection, with both versions and the address of the releases page.

## Installation

1. Download the `.sh3p` file from the [releases page](https://github.com/msterhuj/sh3d-realtime-collaboration/releases).
2. Double-click it: Sweet Home 3D installs the plug-in.

Every participant installs the same version. The plug-in never updates itself, and the host does not pass it on to guests.

## Opening a home to the network (host)

1. Open the home, saved or not, then **Session > Open to network…**.
2. Enter your display name, the port (7654 by default) and, if you want, a password. The password is never remembered.
3. The plug-in checks the home's models, textures and images. If guests would refuse any of them, opening is refused with the list of the objects at fault.
4. A dialog lists the `IP:port` addresses to give to guests, with a "Copy" button. The Tailscale address is labelled.

Only the host saves the `.sh3d`, with Ctrl+S as usual. **Session > Close to network** ends the session for everyone; so does closing the window or quitting Sweet Home 3D.

## Joining a home (guest)

1. **Session > Join…**.
2. Enter your display name, the `IP:port` address given by the host (port 7654 if omitted) and the password, if any.
3. The home opens in a new window; the home open in the current window is left untouched.

During the session, the guest keeps a local copy of the home in `Documents/Sweet Home 3D Realtime`. **Session > Leave session** ends it; the window then becomes an ordinary home.

## During the session

- Everything the `.sh3d` saves is synchronized. Selection, displayed level, zoom and camera stay each participant's own.
- Two concurrent changes to the same property of an object (its position, its color…) are settled as a whole: the last one received by the host wins, and a deletion wins over a change.
- Ctrl+Z only undoes your own changes.
- The bar at the bottom of the window shows your role and the connection state. The "Session" button opens the list of participants and the session log, also kept in `Documents/Sweet Home 3D Realtime/Journaux`.

## Remote work: Tailscale

The plug-in does not handle the Internet: the guest must be able to reach the host's address directly, as on the same local network. To work remotely, participants go through a mesh VPN such as [Tailscale](https://tailscale.com): everyone installs it and joins the same Tailscale network, then the guest enters the host's Tailscale address (`100.x.y.z:port`), labelled in the addresses dialog.

The plug-in does not encrypt traffic: on a local network, someone listening to the traffic sees the home. Tailscale encrypts the connection.

## Firewall

When opening to the network, the host's system firewall may ask whether Sweet Home 3D (or Java) may accept incoming connections: allow it, or guests can't connect.

If a guest can't connect, check that both computers are on the same network (or on Tailscale), that the host's firewall allows Sweet Home 3D, and that the port is right.

## Giving Sweet Home 3D more memory

A large home can exceed the memory allocated to Sweet Home 3D, with or without the plug-in. The default maximum memory depends on the installation: 640 MiB on 32-bit Windows, 1 GiB on 32-bit Linux and in the portable version, up to about 2 GiB elsewhere. To raise it, quit Sweet Home 3D, then:

- **Windows**: create a text file `SweetHome3D.l4j.ini` in the folder of `SweetHome3D.exe`, containing for example `-Xmx1g` for 1 GiB. On 32-bit Windows, Java can hardly go beyond 1 GiB: too large a value keeps it from starting.
- **macOS**: open the `Contents/app/SweetHome3D.cfg` file of the Sweet Home 3D application (right-click > Show Package Contents) and change, under `[JavaOptions]`, the line `java-options=-Xmx2000m`, for example to `java-options=-Xmx6g` for 6 GiB.
- **Linux**: in the `SweetHome3D` script, replace the `-Xmx1024m` (or `-Xmx2g`) option, for example with `-Xmx4g` for 4 GiB.

Don't go beyond the computer's physical memory. These settings come from the [Sweet Home 3D FAQ](https://www.sweethome3d.com/faq.jsp).

## Development

- `./gradlew build` compiles, tests and produces `build/libs/RealTimeCollaboration-<version>.sh3p`. Some tests open a Sweet Home 3D window: they need a display (`xvfb-run` on headless Linux), otherwise they are skipped.
- `./gradlew test -Psh3dJars=<folder> --tests sh3drealtime.ActionRewiringTest` replays the integration test against the jars of an installed Sweet Home 3D, for example 7.6.1 (the application's `Contents/app` on macOS), whose jars are not published.
- `./gradlew runTwoInstances` launches two isolated Sweet Home 3D instances with the plug-in; `-Psh3d=<executable>` for an installed Sweet Home 3D.
- Publishing a release: push a `v<version>` tag, where `<version>` is the one in `src/main/resources/ApplicationPlugin.properties`.
- [Manual UI checklist](docs/manual-checklist.md), to go through before a release.

## FAQ

### Was this plug-in written with AI?

Yes. I created it for a personal need: working with others on the same Sweet Home 3D plan.

- **From me**: the idea, the architecture and the design choices (the host is the source of truth, last write wins per property group, Ctrl+Z only undoes your own actions, received contents are checked…). They are recorded in the [spec](.scratch/sync-temps-reel/spec.md), the [architecture decisions](docs/adr/) and the [glossary](GLOSSARY.md), in French.
- **From AI**: the implementation, that is the code and the tests, written by Claude (Anthropic) with Claude Code, from this spec and its [tickets](.scratch/sync-temps-reel-v1/issues/).

I review the code and take responsibility for it.

### Are contributions accepted?

Yes: bug reports (attaching the session log helps a lot), proposals and pull requests. A contribution made with the help of AI is welcome, provided you say so in the pull request and have reviewed and understood what it proposes.

### Is this plug-in affiliated with the Sweet Home 3D project?

No. It is an independent plug-in, unaffiliated with the publishers of Sweet Home 3D.

## License

GPL-3.0-or-later, see [LICENSE](LICENSE).
