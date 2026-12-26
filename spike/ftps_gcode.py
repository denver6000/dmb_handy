"""THROWAWAY SPIKE: can we get the G-code of the current print from a Bambu P1S?

Read-only: it asks for the status, lists files and downloads one. It changes nothing on the printer.
Run it while something is printing, with the app closed.

    python spike/ftps_gcode.py --test                       check the parsing, no printer needed
    python spike/ftps_gcode.py <ip> <serial>                find and download the current print
    python spike/ftps_gcode.py <ip> <serial> --file /x.3mf  download this file instead
"""
import argparse
import ftplib
import getpass
import io
import json
import re
import socket
import ssl
import struct
import tempfile
import time
import zipfile
from pathlib import Path, PurePosixPath

CA_FILE = Path(__file__).parents[1] / "app/src/main/res/raw/bbl_ca.pem"
MQTT_PORT, FTPS_PORT = 8883, 990
SEARCH_FOLDERS = ["/cache/", "/"]
# Only these are ever sent. None of them can write, rename or delete a file.
READ_ONLY_COMMANDS = {"USER", "PASS", "PBSZ", "PROT", "TYPE", "PASV", "LIST", "RETR"}
MAX_BYTES = 300 * 1024 * 1024
STATUS_FIELDS = ["gcode_state", "subtask_name", "gcode_file", "layer_num", "total_layer_num", "mc_percent"]


# --- TLS: nothing secret is sent before both checks pass ------------------------------------------

def tls_context():
    context = ssl.create_default_context(cafile=str(CA_FILE))
    context.verify_flags &= ~ssl.VERIFY_X509_STRICT  # Bambu's CA has no key usage extension
    context.check_hostname = False  # the serial is only in the CN, so check_serial does this
    return context


def check_serial(tls, serial):
    subject = dict(pair for group in tls.getpeercert()["subject"] for pair in group)
    if subject.get("commonName") != serial:
        tls.close()
        raise SystemExit(f"Stopped: that device is {subject.get('commonName')}, not {serial}.")


def open_tls(context, ip, port, serial):
    raw = socket.create_connection((ip, port), timeout=15)
    try:
        tls = context.wrap_socket(raw)
    except Exception:
        raw.close()
        raise
    check_serial(tls, serial)
    return tls


# --- Step 1, MQTT: what is printing? --------------------------------------------------------------

def mqtt_packet(first_byte, body):
    size, length = bytearray(), len(body)
    while True:
        length, low_bits = divmod(length, 128)
        size.append(low_bits | (0x80 if length else 0))
        if not length:
            return bytes([first_byte]) + bytes(size) + body


def mqtt_string(text):
    data = text.encode()
    return struct.pack(">H", len(data)) + data


def read_mqtt(stream):
    def exact(count):
        data = stream.read(count)
        if len(data) < count:
            raise ConnectionError("the printer closed the MQTT connection")
        return data

    first_byte, length = exact(1)[0], 0
    for position in range(4):
        byte = exact(1)[0]
        length += (byte & 0x7F) << (7 * position)
        if byte < 128:
            return first_byte, exact(length)
    raise ValueError("MQTT length field is longer than 4 bytes")


def current_print(sock, serial, access_code, wanted=STATUS_FIELDS, extra=()):
    """Ask once for the full status. Waits for the wanted fields, and keeps any extra ones it sees."""
    stream = sock.makefile("rb")
    sock.sendall(mqtt_packet(0x10, mqtt_string("MQTT") + bytes([4, 0xC2]) + struct.pack(">H", 60)
                             + mqtt_string("dmbhandy-spike") + mqtt_string("bblp") + mqtt_string(access_code)))
    first_byte, body = read_mqtt(stream)
    if first_byte >> 4 != 2 or body[1] != 0:
        raise SystemExit("Stopped: MQTT login refused.")
    sock.sendall(mqtt_packet(0x82, b"\x00\x01" + mqtt_string(f"device/{serial}/report") + b"\x00"))
    ask = json.dumps({"pushing": {"sequence_id": "1", "command": "pushall"}}).encode()
    sock.sendall(mqtt_packet(0x30, mqtt_string(f"device/{serial}/request") + ask))

    known, stop_at = {}, time.monotonic() + 20
    while time.monotonic() < stop_at and not all(name in known for name in wanted):
        try:
            first_byte, body = read_mqtt(stream)
        except TimeoutError:
            break
        if first_byte >> 4 == 3:
            topic_length = struct.unpack(">H", body[:2])[0]
            report = json.loads(body[2 + topic_length:]).get("print", {})
            for name in (*wanted, *extra):
                if name in report:
                    known.setdefault(name, report[name])  # later reports can be partial
    sock.sendall(b"\xe0\x00")
    return known


# --- Step 2, FTPS: find and download the file -----------------------------------------------------

class PrinterFtp(ftplib.FTP_TLS):
    """ftplib expects plain FTP that switches to TLS later. The printer wants TLS from the first byte."""

    def __init__(self, context, ip, serial):
        super().__init__(context=context, timeout=15)
        self.host, self.serial, self.reused = ip, serial, []
        self.sock = open_tls(context, ip, FTPS_PORT, serial)
        self.af = self.sock.family
        self.file = self.sock.makefile("r", encoding=self.encoding)
        self.welcome = self.getresp()

    def putline(self, line):
        if line.split(" ")[0].upper() not in READ_ONLY_COMMANDS:
            raise SystemExit("Stopped: refused to send a command that isn't read-only.")
        print("   ->", "PASS ********" if line.upper().startswith("PASS") else line)
        super().putline(line)

    def getmultiline(self):
        answer = super().getmultiline()
        print("   <-", answer)
        return answer

    def ntransfercmd(self, cmd, rest=None):
        """The second connection, for the file itself. It offers to continue the first one's TLS session."""
        raw, size = ftplib.FTP.ntransfercmd(self, cmd, rest)
        try:
            data = self.context.wrap_socket(raw, session=self.sock.session)
        except Exception:
            raw.close()
            raise
        self.reused.append(data.session_reused)
        if not data.session_reused:  # a continued session was already checked
            check_serial(data, self.serial)
        return data, size

    def receive(self, cmd, on_chunk):
        # Not retrbinary: it waits for a TLS goodbye, which some printers may never send.
        self.voidcmd("TYPE I")
        with self.transfercmd(cmd) as data:
            while chunk := data.recv(64 * 1024):
                on_chunk(chunk)
        self.voidresp()

    def models_in(self, folder):
        listing = bytearray()
        try:
            self.receive(f"LIST {folder}", listing.extend)
        except ftplib.error_perm as error:
            print(f"   can't list {folder}: {error}")
            return []
        return parse_listing(folder, listing.decode("utf-8", "replace"))


def parse_listing(folder, text):
    """Turn `-rw-r--r-- 1 root root 1234 Jan 01 12:00 My file.3mf` into (path, size)."""
    found = []
    for line in text.splitlines():
        parts = line.split(None, 8)
        if len(parts) == 9 and line[0] == "-" and parts[4].isdigit() and parts[8].lower().endswith(".3mf"):
            found.append((folder + parts[8], int(parts[4])))
    return found


def simplify(name):
    name = re.sub(r"(\.gcode)?\.3mf$", "", name.lower())
    return "".join(letter for letter in name if letter.isalnum())


def find_model(files, status):
    """gcode_file may point into the printer's memory, so the print's name is tried as well."""
    names = {simplify(status.get("subtask_name", ""))}
    gcode_file = PurePosixPath(status.get("gcode_file", ""))
    if gcode_file.suffix.lower() == ".3mf":
        names.add(simplify(gcode_file.name))
    names.discard("")
    return [file for file in files if simplify(PurePosixPath(file[0]).name) in names]


def download(ftp, path, size, target):
    if size > MAX_BYTES:
        raise SystemExit(f"Stopped: {path} is {size / 1e6:.0f} MB, more than this test downloads.")
    received, shown_at, started = 0, 0.0, time.monotonic()
    with open(target, "wb") as out:
        def on_chunk(chunk):
            nonlocal received, shown_at
            received += len(chunk)
            if received > MAX_BYTES:
                raise SystemExit("Stopped: the file is larger than this test downloads.")
            out.write(chunk)
            if time.monotonic() - shown_at > 2:
                shown_at = time.monotonic()
                print(f"   {received / 1e6:.1f} of {size / 1e6:.1f} MB")

        ftp.receive(f"RETR {path}", on_chunk)
    seconds = max(time.monotonic() - started, 0.001)
    print(f"   {received:,} bytes in {seconds:.1f} s = {received / 1e6 / seconds:.2f} MB/s")
    if size and received != size:
        raise SystemExit(f"Stopped: expected {size:,} bytes, so the file is incomplete.")


# --- Step 3: is there G-code inside? --------------------------------------------------------------

def show_gcode(model, status):
    with zipfile.ZipFile(model) as archive:
        plates = sorted(name for name in archive.namelist() if re.fullmatch(r"Metadata/plate_\d+\.gcode", name))
        print("   G-code inside:", ", ".join(plates) or "none")
        if not plates:
            return False
        wanted = re.search(r"plate_\d+\.gcode", status.get("gcode_file", ""))
        name = next((plate for plate in plates if wanted and plate.endswith("/" + wanted[0])), plates[0])

        layers = moves = travels = 0
        examples = []
        # Read line by line: a big print's G-code can be hundreds of MB once unzipped.
        with archive.open(name) as raw:
            for line in io.TextIOWrapper(raw, encoding="utf-8", errors="replace"):
                line = line.strip()
                if line.startswith(("; CHANGE_LAYER", ";LAYER_CHANGE")):
                    layers += 1
                elif re.match(r"G[0-3] ", line) and re.search(r" [XY]", line):
                    extrudes = re.search(r" E(-?[\d.]+)", line)
                    if extrudes and float(extrudes[1]) > 0:
                        moves += 1
                        if layers and len(examples) < 6:
                            examples.append(line)
                    else:
                        travels += 1
    print(f"   {name}: {layers} layers, {moves:,} moves that print, {travels:,} that only travel")
    print("   the printer says:", status.get("total_layer_num", "?"), "layers")
    print("   first printed moves:")
    for line in examples:
        print("     ", line)
    return moves > 0


# --- Running it -----------------------------------------------------------------------------------

def self_test():
    listing = ("drwxr-xr-x 1 root root 0 Jan 01 12:00 cache\r\n"
               "-rw-r--r-- 1 root root 1234 Jan 01 12:00 Twisted vase.gcode.3mf\r\n"
               "-rw-r--r-- 1 root root 99 Jan 01 12:00 notes.txt\r\n")
    files = parse_listing("/cache/", listing)
    assert files == [("/cache/Twisted vase.gcode.3mf", 1234)], files
    assert find_model(files, {"subtask_name": "Twisted vase", "gcode_file": "/data/Metadata/plate_1.gcode"}) == files
    assert find_model(files, {"subtask_name": "", "gcode_file": "Twisted_vase.gcode.3mf"}) == files
    assert find_model(files, {"subtask_name": "Vase"}) == []
    assert find_model(files, {}) == []
    print("Parsing: all checks passed")


def run(ip, serial, file):
    context = tls_context()
    with open_tls(context, ip, MQTT_PORT, serial) as mqtt:
        print(f"Certificate OK: this is {serial}")
        access_code = getpass.getpass("Access code (hidden): ").strip()
        if not access_code or not access_code.isprintable():
            raise SystemExit("Stopped: no usable access code.")
        print("\n1. What is printing? (MQTT)")
        status = current_print(mqtt, serial, access_code)
    for name in STATUS_FIELDS:
        print(f"   {name} = {status.get(name, '(not sent)')!r}")

    print("\n2. Find the file (FTPS)")
    ftp = PrinterFtp(context, ip, serial)
    try:
        ftp.login("bblp", access_code)
        ftp.prot_p()  # encrypt the file connection too
        files = [found for folder in SEARCH_FOLDERS for found in ftp.models_in(folder)]
        print("   TLS session continued, for each listing:", ftp.reused)
        matches = [found for found in files if found[0] == file] if file else find_model(files, status)
        if not matches:
            print(f"\nResult: NO matching file among {len(files)}. To try one of these, add --file \"<path>\":")
            for path, size in files[:20]:
                print(f"   {path}  ({size / 1e6:.1f} MB)")
            return
        if len(matches) > 1:
            print("   several match, using the first:", ", ".join(path for path, _ in matches))

        print("\n3. Download it")
        path, size = matches[0]
        target = Path(tempfile.mkdtemp(prefix="dmbhandy-")) / "print.3mf"
        download(ftp, path, size, target)
    finally:
        ftp.close()

    print("\n4. Look inside")
    works = show_gcode(target, status)
    print(f"\nResult: {'YES, we can get the G-code.' if works else 'the file has no G-code to draw.'}")
    print("Saved at", target)


def main():
    parser = argparse.ArgumentParser(description="Throwaway G-code download test (read-only)")
    parser.add_argument("ip", nargs="?")
    parser.add_argument("serial", nargs="?")
    parser.add_argument("--file", help="download this path instead of searching for the current print")
    parser.add_argument("--test", action="store_true", help="only check the parsing")
    args = parser.parse_args()
    self_test()
    if args.test:
        return
    if not (args.ip and args.serial):
        parser.error("the printer's IP address and serial number are required")
    try:
        run(args.ip, args.serial, args.file)
    except (OSError, EOFError, ValueError, ftplib.Error, zipfile.BadZipFile) as error:
        raise SystemExit(f"\nStopped: {type(error).__name__}: {error}")


if __name__ == "__main__":
    main()
