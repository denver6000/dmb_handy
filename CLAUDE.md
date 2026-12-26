# DMB Handy

Android app (Kotlin, Jetpack Compose) that replaces Bambu Handy for a Bambu Lab P1S running in
LAN Only Mode and Developer Mode. It talks to the printer directly, with no Bambu cloud.

## How to work with me

I'm building this to learn the ins and outs, not only to get a finished app.

- **Include me in decisions.** For choices that shape the app (architecture, libraries, protocol
  handling, UX), show me the real options, their trade-offs and your recommendation, then let me
  choose. Make routine choices yourself and mention them.
- **Explain how things work underneath**, not only which API to call. For protocols, show the actual
  bytes or messages.
- **Leave me meaningful pieces to write**, about 5-10 lines each, where the logic or a design choice
  is interesting. Set up the surrounding code, mark the spot with a `TODO`, and explain what to
  consider. Don't hand me boilerplate.
- **Work in small steps** I can run and understand before we move on.
- **Prefer building it ourselves when that teaches something** and the scope is manageable. Tell me
  when a library is the wiser choice, and why.
- **Separate what is verified from what is assumed**, especially about printer behavior, since most
  protocol documentation is community-made.

## Decisions so far

- Write our own minimal MQTT 3.1.1 client (QoS 0 only) instead of using a library. Keep it behind a
  small interface so Eclipse Paho can replace it if needed.

## Printer interfaces

All three are served by the printer over TLS. The login is user `bblp` plus the LAN access code, sent
once per connection. Ports and certificates were checked on the real printer. Of the logins, only
MQTT has been tested; camera and FTPS have not.

| Port | Protocol | Used for |
|---|---|---|
| 8883 | MQTT | Status (`device/<serial>/report`) and commands (`device/<serial>/request`) |
| 6000 | Custom TCP | Camera, as a stream of JPEGs |
| 990 | Implicit FTPS | Files on the SD card |

- Status reports contain only changed fields. Send `pushing.pushall` once after connecting, then merge
  updates. Avoid repeating it more than every 5 minutes.
- The certificate is issued by Bambu's private `BBL CA`, and its name is the printer's serial number,
  not its IP address. Validate both before sending the access code. Never disable certificate checks.

### Observed on the real printer (MQTT, 2026-12-25, `spike/mqtt_login.py`)

- The hand-written CONNECT, SUBSCRIBE and `pushall` PUBLISH packets (QoS 0) were accepted.
- The first report after `pushall` was about 4.7 KB with 63 fields under `print`; later ones were about
  120-145 bytes with 4-5 fields.
- One attempt with a wrong code (10 characters instead of 8) got no CONNACK: the printer closed the
  connection. Seen once, so treat "closed right after CONNECT" as a likely bad code, not a certain one.
- Reports can stop for 10 seconds or more. The client needs PINGREQ to tell a quiet printer from a
  dead connection.
- The certificate has the serial only in the subject CN, so the name check has to be done by hand.
  Python 3.13+ also needs `VERIFY_X509_STRICT` cleared for this CA.

### Observed from the Android app (2026-12-26)

- Android accepts the `BBL CA` certificate without special settings; only the CN check is done by hand.
- Status works with the names `nozzle_temper`, `bed_temper`, `mc_percent` and `mc_remaining_time`. That the
  last one is in minutes still comes from community docs.

Protocol reference: https://github.com/Doridian/OpenBambuAPI

## Safety

- Never put the access code in source code, logs, commits or chat.
- Ask me before sending any command that changes what the printer is doing.
