# Orbit sync service (runs on Nexus)

Orbit keeps a full copy of its ideas, rooms and things on each device. This
service on Nexus holds the master copy so the Pixel 9 Pro XL, the Tab S7+ and
Jenna's phone see the same house, and it reads Home Assistant for rooms and
devices. Devices reach it over Tailscale only.

- No passwords or tokens on any device: the service asks Tailscale who is
  calling (`tailscale whois`) and looks them up in `people.json`.
- Home Assistant is read, never written: the service renders a template
  through `POST /api/template`, which changes nothing in the house. The
  Home Assistant token stays in the service's environment on Nexus.
- One copy of the database a day goes to `backups/`, and the last 30 are kept.
- Python 3.9 or newer, standard library only. Nothing to `pip install`.

## Set it up

1. Copy `orbit_sync.py` to Nexus, for example `/opt/orbit-sync/orbit_sync.py`.
2. Make the data folder and the list of people:

   ```bash
   mkdir -p ~/orbit-sync
   cat > ~/orbit-sync/people.json <<'JSON'
   {
     "people": [
       {"name": "Jon", "role": "owner", "match": ["JON_TAILSCALE_LOGIN"]},
       {"name": "Jenna", "role": "guest", "match": ["JENNAS_DEVICE_NAME"]}
     ]
   }
   JSON
   ```

   `match` takes a Tailscale login (as `tailscale status` shows it) or a
   device name. An owner can see and change everything. A guest sees only
   rooms, things and House, Build, Fix and Gear ideas, can add new ideas, and
   can fix their own new ideas until the owner picks them up. Anyone not
   listed is turned away.

3. Add a systemd unit, `/etc/systemd/system/orbit-sync.service`:

   ```ini
   [Unit]
   Description=Orbit sync
   After=network-online.target tailscaled.service

   [Service]
   User=YOUR_USER
   Environment=ORBIT_DATA=/home/YOUR_USER/orbit-sync
   Environment=ORBIT_PORT=8767
   Environment=HA_URL=http://HOME_ASSISTANT:8123
   EnvironmentFile=-/etc/orbit-sync.env
   ExecStart=/usr/bin/python3 /opt/orbit-sync/orbit_sync.py
   Restart=on-failure

   [Install]
   WantedBy=multi-user.target
   ```

   Put the Home Assistant long-lived token in `/etc/orbit-sync.env` as
   `HA_TOKEN=...` (readable by root and the service user only). A token from
   a Home Assistant user that isn't an administrator is enough.

4. `sudo systemctl enable --now orbit-sync`, then from a device on the
   tailnet: `curl http://NEXUS_TAILSCALE_IP:8767/orbit/me`. It should answer
   with your name and role.

The user running the service has to be allowed to run `tailscale whois`
(the default on Linux). Keep port 8767 off the public internet; Tailscale is
the only way in.

Port 8766 on Nexus belongs to the Life OS service, so Orbit uses 8767. Before
you start it, `ss -ltn | grep 8767` should print nothing.

## What the app calls

| Call | What it does |
| --- | --- |
| `GET /orbit/health` | `{"ok": true}`, no lookup |
| `GET /orbit/me` | `{"name", "role"}` for the calling device |
| `POST /orbit/sync` | `{"since", "changes": [{"type", "uid", "fields", "times"}]}` in; the merged changes since `since`, the new `seq`, and what was accepted or refused out |
| `PUT/HEAD/GET /orbit/media/NAME` | Photos, stored once by their unique file name |
| `POST /orbit/ha/refresh` | Owner only: reads Home Assistant's areas and devices into rooms and things |

Each field carries the time it was last set, and the newest time wins field
by field. A delete is a `deleted` field with a time, so it reaches every
device.

## Tests

```bash
cd server && python3 -m unittest -v
```
