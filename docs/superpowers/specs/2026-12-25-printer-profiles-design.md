# Printer profiles: design

Status: approved 2026-12-25, with Hilt for dependency injection

## What and why

Save printers once, then tap one on the home page to connect. This comes before the MQTT client so
that the client has real saved credentials to connect with.

## In this version

- Home page listing saved printers, with a message and an Add button when there are none.
- Add, edit and delete a printer.
- Tapping a printer opens a placeholder printer page showing its name. MQTT connects there later.

## Not in this version

- Any network traffic, including checking that the printer is reachable.
- Finding printers automatically, or reading the serial from the certificate.
- Online/offline badges on the home page.

## Must never happen

- The access code appears in the database in readable form, in logs, or in the home page's data.
- A failed decryption crashes the app or deletes the profile.

## Screens

```text
Printers                     Add / Edit printer
+-----------------------+    +-----------------------+
| Garage P1S          : |    | Name         [      ] |
| 192.168.1.20           |    | IP address   [      ] |
+-----------------------+    | Serial       [      ] |
|                   (+) |    | Access code  [......] |
+-----------------------+    |                [Save] |
                             +-----------------------+
```

- Tap a printer: open its page. Menu (`:`): Edit or Delete. Delete asks for confirmation.
- The access code is hidden while typing, with a button to show it.
- When editing, the access code box is empty with the hint "Leave blank to keep the current code".
  The saved code is never shown again.
- Errors appear under the field they belong to. A serial that is already saved shows
  "This printer is already saved".

The starter app's Home/Favorites/Profile navigation is removed.

## Data

Table `printer_profiles`:

| Column | Type | Notes |
|---|---|---|
| `id` | Long | Primary key, generated |
| `name` | String | Display only |
| `host` | String | IP address or host name; editable because it can change |
| `serial` | String | Unique; trimmed and uppercased before saving |
| `encryptedAccessCode` | ByteArray | Never the readable code |

The home page uses a `PrinterProfile` with only `id`, `name`, `host` and `serial`. The code is not part
of it, so it cannot leak through the UI by accident.

### Validation

| Field | Rule |
|---|---|
| Name | Not blank |
| Host | Not blank, no spaces, no `http://` or port |
| Serial | 15 letters or digits (length from community docs; matches our P1S) |
| Access code | Exactly 8 characters; may be blank only when editing |

Codes are not limited to digits, because we have only seen one printer's.

## Encrypting the access code

- AES-256-GCM, with a key created inside Android Keystore. The app can use the key but can't read it out.
- Each encryption gets a new random IV (a value that makes the same code encrypt differently each time).
  It isn't secret, so it is stored in front of the encrypted bytes: `[12-byte IV][ciphertext + tag]`.
- GCM also detects tampering: changed bytes fail to decrypt rather than giving a wrong code.
- The code is decrypted only when connecting.
- The key doesn't leave the phone. After restoring a backup on a new phone, decryption fails, and the
  app says "Enter the access code again" and keeps the profile. This is handled when the code is read,
  so nothing is excluded from backups. The backup does include name, IP address and serial.

## Structure

```text
HomeScreen / EditScreen -> ViewModel -> PrinterProfileRepository -> ProfileDao (Room)
                                                                 -> Encrypter (Keystore)
```

- `Encrypter` is an interface with `encrypt` and `decrypt`. `AesGcmEncrypter` implements it, and
  creates and saves its own key in Keystore. Tests override `key()` to run it on the PC.
- `PrinterProfileRepository`:
  - `profiles: Flow<List<PrinterProfile>>`
  - `suspend fun get(id): PrinterProfile?`
  - `suspend fun add(...)`, `suspend fun update(...)`: saved, or "serial already saved"
  - `suspend fun delete(id)`
  - `suspend fun accessCode(id)`: the code, or "must be entered again"

## Approaches considered

| Choice | Options | Picked |
|---|---|---|
| Access code storage | Plain in Room; encrypted in Room; not stored | **Encrypted in Room** (your choice). Plain is readable on a rooted phone. Not storing it defeats tap-to-connect. |
| Dependency injection | By hand; Hilt | **Hilt** (your choice) |
| Moving between screens | Navigation Compose | **Navigation Compose** (your choice) |
| Who owns the later connection | ViewModel; repository; foreground service | **Repository** (my pick, no objection). A separate `PrinterRepository`, not this one. |

## My calls, open to change

- **Type-safe routes** in Navigation Compose, using kotlinx.serialization.
- **Versions:** Room 2.8.5, KSP 2.3.16, Navigation Compose 2.10.2, Lifecycle 2.11.0, Hilt 2.59.2. They
  build together. KSP 2.2.10-2.0.2 does not work with the Gradle plugin's built-in Kotlin. Room 3 is
  still a release candidate.
- **compileSdk 37**, required by the AndroidX versions in use. targetSdk stays at 36.

## Testing

- On the PC: validation, and the repository with a fake DAO and fake encrypter.
- On an emulator or phone: the unique serial rule in Room, and real Keystore encryption: the round
  trip, two encryptions of the same code differing, and tampered bytes being rejected.

## Pieces for you to write

1. The validation rules.
2. What `update` does when the access code is left blank.
3. Joining and splitting the IV and the encrypted bytes.
