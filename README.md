# Orbit

A place to dump every idea, then have it swing back around at a good time.

- **Catch** thoughts fast: home screen box, voice, Quick Settings tile, share sheet, launcher shortcuts, Ctrl+Enter on a keyboard cover.
- **Resurface**: thoughts come back only at your chosen review time and days. "Still excites me" brings an idea back sooner; "Not now" spaces it further out (1 → 3 → 7 → 14 → 30 → 60 → 90 days).
- **Notes**: write or say several thoughts at once, one per line (or say "next note" between them), from the Notes tab, the *Jot notes* tile or a launcher shortcut. Orbit files notes about the same thing into topics, names them, picks out the to-dos ("I need to…", "[ ] …") into one checklist, and links notes to related ideas. It all runs on the device. Move a note or rename a topic and Orbit leaves your choice alone.
- **In motion**: start an idea with one tiny next step. Things you've started but not touched in a week come back with "Still on this?"
- **Build**: on an app or project idea, tap *Write a spec* and the Nexus hub turns it into a one-page plan. Orbit doesn't make repos itself: *Copy hand-off* gives whoever makes your repos (Helios or Claude Code) the spec and the self-updating setup to use. Paste the repo's link back in, then *Copy build prompt* hands it to Claude Code.
- **AI**: Expand, naming a photo and specs all go to the Nexus hub over Tailscale (`/atlas/ask-claude`; Hermes first, then the Nexus brain). Orbit keeps no API keys or tokens, only the hub's address in Settings.
- **House**: rooms (by floor) and systems (heating, plumbing, electrical, solar, network, smart home, garage air), each with its own page: open ideas, things in the room, upkeep, past projects and photos. Add an idea right from a room. Rooms and devices can be read from Home Assistant through Nexus; Orbit only reads and never changes anything there.
- **The model**: measure a room (a rectangle, or wall by wall), tap its doors, windows and outlets onto the walls, and place ideas in it on a plan or a 3D dollhouse. Drag one and the checks follow it: fit, door swings, walkway, power, camera and sensor reach, Zigbee range, clashes and cost give a yes, maybe or no, which the Nexus hub can weigh. Rooms on a floor line up by a shared doorway.
- **The camera**: on a phone or tablet with ARCore (the Pixel 9 Pro XL has it), scan a room by aiming at each corner, its doors and the ceiling, and see placed ideas standing at full size in the real room, colored by their verdict. Move one by aiming at the floor. Devices without ARCore don't show the camera buttons.
- **Sync**: the Pixel and the Tab stay in step through Orbit's sync service on Nexus (`server/`, port 8766) over Tailscale. Works offline; each field keeps the time it was set and the newest wins. Photos upload once. Nexus keeps a dated copy every day.
- **Jenna**: a device Nexus lists as a guest sees the house side only and can add House, Build, Fix and Gear ideas, marked as hers.
- Built for the Galaxy Tab S7+ and Pixel 9 Pro XL (two-pane layouts on the tablet, navigation rail), works on other phones too.

Every push to `main` builds a signed APK and publishes it as a GitHub Release; the app updates itself from there.

The sync service's setup on Nexus is in [server/README.md](server/README.md).
