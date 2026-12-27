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
- The app will be released for free to other users. Don't build in anything that only fits my printer, and
  never commit real addresses, serial numbers or print names.
- Also support printers in normal cloud mode, over the same local connection. Bambu's newer firmware is
  reported to block Pause and Stop there, so the app should point to Bambu Handy instead. Not tested yet.
- Support other Bambu models too. The first release covers P1P, P1S, A1 and A1 mini. The model comes from the
  start of the serial number (`PrinterModel`), so users don't pick it.
- Detect whether there is an AMS from the status (`print.ams.ams[]`). Never ask the user. With none, show the
  outside spool.
- In the 3D Workshop, draw the AMS only when one is detected, shaped like the real one: the closed AMS on top of a
  P1S, the open AMS lite beside an A1.
- Up close, print and AMS data float in the scene as 3D panels next to the printer. Tapping a panel moves the
  camera to it.
- Pause, Stop and Light are thick keys on the lower part of the print card and turn along with it (`Controls.kt`). The
  card's progress bar is also the layer slider: it shows the printer's percentage, and follows the layer while you look at
  another one, with "Live" to go back. No separate controls in the scene. Tried and rejected: a flat bar at the bottom, a
  control box with a red stop button (its icons and colours didn't match the rest), and keys that float on their own.
- The print in the scene has its real form, taken from the G-code (`data/gcode/`): the outer walls of each layer,
  stacked. Progress is the share of filament laid down, found from the layer and the printer's percentage. Without
  the file, fall back to the printer's percentage and no form.
- Draw the Workshop with SceneView, which uses Google's Filament engine, in `ui/workshop/`. SceneView 4.82.1 needs
  Kotlin 2.4, so `build.gradle.kts` overrides the older Kotlin that the Android plugin brings.
- The Workshop is the home screen, and follows the approved design boards closely: shapes, camera and colours in
  `ui/workshop/` are ported from them. The scene has no lights. Every shape has flat colours that already include the
  shading. Ask before changing the look.
- Adding a printer happens in the room, on the free spot that was tapped. A panel asks one question at a time, with a
  picture of the printer's own screen. The serial comes first, as it tells which printer to draw. The menu paths in
  `FindIt.kt` come from SimplyPrint's guide of June 2026 and haven't been compared with real printers.
- Editing and removing a printer happens on the back of its print card (`Details.kt`), turned by a swipe or its round
  arrow. One detail at a time. The access code is never shown, only replaced, and the serial can't be changed.
  Only a new address or code reconnects. Removing always asks first, and only deletes what is on the phone.
- A printer that isn't connected stands alone above a panel that offers what most likely needs changing: the address,
  or the access code when the login failed.
- SceneView mixes see-through colours as real light, so a faint glow looks much weaker than in a design. Paint the
  mixed colour instead, like `LampLight` does.
- Up close, the 3D edges of the printer light up in yellow and those of the AMS in blue, each with a line in the same
  colour to its panel (`Outlines.kt`). They replace the dots of the design boards. Nearer objects cover them.
- Light switches the printer's light with `system.ledctrl`, over the open MQTT connection. It waits up to 5 seconds for
  the printer to report the new state, and says so if that never comes. A press without a connection is never sent later.
- Pause, Resume and Stop send `print.pause`, `print.resume` and `print.stop`, and wait up to 15 seconds for the printer's
  `gcode_state` to change. Pause goes right away. Stop asks first, on the card, with "Don't stop" where Stop was, so a
  double tap is harmless. The docs suggest QoS 1, but we send QoS 0 and trust only the status.
- The print is one mesh with its layers stored from the bottom up. Showing fewer layers means drawing only the
  first part of it. The debug build has a second icon, "Handy 3D test", which never contacts a printer.

## Printer interfaces

All three are served by the printer over TLS. The login is user `bblp` plus the LAN access code, sent
once per connection. Ports and certificates were checked on the real printer. All
three logins have been tested from the app.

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
- Camera (port 6000): the documented 80-byte login works, with small-part-first numbers. Each picture has a
  16-byte header that starts with its size, then a JPEG. Not checked: the rest of the header, the picture
  rate, and what a wrong code does.

### Commands on the real printer (2026-12-27, from the Android app, in Developer Mode)

- `print.pause`, `print.resume` and `print.stop` worked during a real print, sent with QoS 0. How long the printer takes to
  report the new state wasn't measured, so the 15 second limit is still a guess.
- `system.ledctrl` with `led_node` `chamber_light` switched the light of our P1S, while nothing was printing.
- With the light on, `lights_report` had `chamber_light` as `on`: the key was lit while the camera showed a lit inside.

### Observed over FTPS (2026-12-26, one print, `spike/ftps_gcode.py` on a computer)

- `bblp` + access code, `PBSZ 0`, `PROT P` and passive mode work. `LIST` and `RETR` ran during a print.
- The running print was in `/`, not `/cache/`. Its name was exactly the MQTT field `gcode_file`, ending in
  `.gcode.3mf`. Community code also handles other cases, such as a path FTPS can't reach.
- A `.3mf` is a zip with the G-code in `Metadata/plate_N.gcode`. N isn't always 1. The zip also has a small
  picture of each plate, `Metadata/plate_N.png`.
- 0.2 MB took 1.3 s including connecting, so the speed for large files is unknown.
- In the G-code, `; CHANGE_LAYER` starts each layer, followed by `; Z_HEIGHT:`. The layer count matched
  `total_layer_num`. Extrusion is relative (`M83`): a move with a positive `E` prints.
- Each file connection continued the first connection's TLS session. Whether the printer requires that is
  unknown, and it matters because Android makes it hard to do.

### Observed over FTPS from the Android app (2026-12-26, during a print)

- Downloading the running print's G-code works from the phone, and the 3D form is built from it. The printing went on.
- The printer's percentage and the share of filament differ: 26% against 16% around layer 21 of 194.

### G-code from Bambu Studio (a Benchy sliced on a computer, 2026-12-26)

- `; FEATURE: Outer wall` marks the walls you can see. One wall can switch to `Overhang wall` and back, and has
  lines like `G1 F9300` in the middle that only set the speed. Neither ends the wall. Curves are `G2`/`G3`.
- Compared with the original model, the form covered 94 to 99.5% of the same area in the seven layers checked.
- `M73 P<percent> R<minutes>` marks where the printer's percentage changes. It follows time, so it already counts
  while heating: 16% at layer 1 of 32 on ours. That `mc_percent` shows exactly these values is an assumption.

### Observed AMS data (2026-12-26, during a print, `spike/ams_check.py`)

- `print.ams.ams[]` lists each AMS with its `tray[]` slots: type (`tray_type`), colour (`tray_color`, RRGGBBAA)
  and a name (`tray_sub_brands`). All four slots were filled in.
- `tray_now` was `1` while slot 2 was printing, so it counts from 0. From the docs, not checked: it is
  `AMS number * 4 + slot`, `254` is the outside spool and `255` is nothing loaded.
- `remain` was `-1` (unknown) for all four slots, so don't rely on filament levels.
- The print file numbers filaments differently from the AMS: filament 3 in the file was in slot 2. Use
  `tray_now` to find the active spool.
- `humidity` is a level, not a percentage: 5 is driest (shown as A) and 1 is most humid (E), going by Bambu
  Studio's source. Ours sent 5. Bambu's wiki advises new desiccant from level C, which is 3 or lower.
- `temp` is the air in the AMS in °C. Ours sent 45.8 during an ABS print; not compared with a thermometer.
- From Bambu Studio's source, not checked on ours: the last hex digit of each AMS's `info` is its kind: 1 AMS,
  2 AMS lite, 3 AMS 2 Pro, 4 AMS HT. Use it before guessing from the printer model.

### Other models (from community code, nothing tested)

| Models | Camera | Certificate |
|---|---|---|
| P1P, P1S, A1, A1 mini | JPEGs on port 6000 | `BBL CA` |
| X1, X1C, X1E | RTSP video on port 322 | Probably `BBL CA` |
| P2S, H2 series, X2D | RTSP on port 322; H2 needs a setting on the printer | Newer authorities, such as `BBL CA2 RSA` |

- One P2S firmware hangs when offered TLS 1.3, so TLS 1.2 may have to be the maximum there.
- H2C, H2D and X2D have two nozzles.
- The first three characters of the serial suggest the model: `01P` P1S, `01S` P1P, `00M` X1C, `03W` X1E,
  `030` A1 mini, `039` A1, `22E` P2S, `094` H2D.

Protocol reference: https://github.com/Doridian/OpenBambuAPI

## Safety

- Never put the access code in source code, logs, commits or chat.
- Ask me before sending any command that changes what the printer is doing.
