"""THROWAWAY SPIKE: log in to a Bambu P1S over MQTT with hand-written bytes.

Read-only: it asks for the printer's status and sends no control commands.

    python spike/mqtt_login.py --test              check the length decoder, no printer needed
    python spike/mqtt_login.py <ip> <serial>       log in and watch reports for 30 seconds
    python spike/mqtt_login.py <ip> <serial> --full   also print each report's whole JSON
"""
import argparse
import getpass
import json
import socket
import ssl
import struct
import time
from pathlib import Path

CA_FILE = Path(__file__).with_name("bbl_ca.pem")
WATCH_SECONDS = 30
KEEPALIVE_SECONDS = 60  # longer than we watch, so this spike never needs to ping

PACKET_NAMES = {2: "CONNACK", 3: "PUBLISH", 9: "SUBACK", 13: "PINGRESP"}
LOGIN_RESULTS = {
    0: "accepted",
    1: "wrong protocol version",
    2: "client ID rejected",
    3: "server unavailable",
    4: "bad username or password",
    5: "not authorized",
}


# --- Your part -----------------------------------------------------------------------------------

def decode_remaining_length(read_byte):
    """Return how many bytes follow the length field in an MQTT packet.

    read_byte() returns the next byte from the printer as an int from 0 to 255.

    Each byte holds two things:
      - low 7 bits: part of the number, least significant part first
      - top bit:    1 means another byte follows, 0 means this is the last one

    Example: 90 4E
      0x90 = 1 0010000  -> value 16, more follows
      0x4E = 0 1001110  -> value 78, last byte
      16 + 78 * 128 = 10000

    The field is never longer than 4 bytes. Raise ValueError if the 4th byte says more follow.
    """
    total = 0
    worth = 1  # what each 1 in this position counts for: 1, 128, 128*128, ...

    for _ in range(4):
        byte = read_byte()
        more_follows = byte >= 128
        value = byte - 128 if more_follows else byte
        total += value * worth
        if not more_follows:
            return total
        worth *= 128

    raise ValueError("MQTT length field is longer than 4 bytes")


# --- Building packets ----------------------------------------------------------------------------

def encode_remaining_length(length):
    out = bytearray()
    while True:
        length, low_bits = divmod(length, 128)
        out.append(low_bits | (0x80 if length else 0))
        if not length:
            return bytes(out)


def mqtt_string(text):
    """MQTT strings are a 2-byte big-endian length followed by the text."""
    data = text.encode("utf-8")
    return struct.pack(">H", len(data)) + data


def packet(first_byte, body):
    return bytes([first_byte]) + encode_remaining_length(len(body)) + body


def connect_packet(access_code):
    flags = 0xC2  # username + password + clean session
    return packet(0x10, mqtt_string("MQTT") + bytes([4, flags])
                  + struct.pack(">H", KEEPALIVE_SECONDS)
                  + mqtt_string("dmbhandy") + mqtt_string("bblp") + mqtt_string(access_code))


def subscribe_packet(topic):
    packet_id = 1
    return packet(0x82, struct.pack(">H", packet_id) + mqtt_string(topic) + bytes([0]))  # QoS 0


def publish_packet(topic, payload):
    return packet(0x30, mqtt_string(topic) + json.dumps(payload).encode("utf-8"))


# --- Connection ----------------------------------------------------------------------------------

def open_tls(ip, serial, port=8883):
    """Connect and prove this is our printer. Nothing secret is sent before this succeeds."""
    context = ssl.create_default_context(cafile=str(CA_FILE))
    # Bambu's CA has no key usage extension, which Python 3.13+ rejects in strict mode.
    context.verify_flags &= ~ssl.VERIFY_X509_STRICT
    # The certificate names the serial in its old-style CN field, which Python's own name check
    # ignores, so we compare it ourselves below. The issuer is still verified by the handshake.
    context.check_hostname = False
    context.verify_mode = ssl.CERT_REQUIRED

    raw = socket.create_connection((ip, port), timeout=10)
    try:
        tls = context.wrap_socket(raw, server_hostname=serial)
    except Exception:
        raw.close()
        raise
    subject = dict(pair for group in tls.getpeercert()["subject"] for pair in group)
    if subject.get("commonName") != serial:
        tls.close()
        raise SystemExit(f"Stopped: that device is {subject.get('commonName')}, not {serial}.")
    return tls


def read_exact(sock, count):
    """TCP can return fewer bytes than we ask for, so keep reading until we have them all."""
    data = bytearray()
    while len(data) < count:
        chunk = sock.recv(count - len(data))
        if not chunk:
            raise ConnectionError("The printer closed the connection.")
        data += chunk
    return bytes(data)


def read_packet(sock):
    first_byte = read_exact(sock, 1)[0]
    length = decode_remaining_length(lambda: read_exact(sock, 1)[0])
    return first_byte, read_exact(sock, length)


# --- Showing what happens ------------------------------------------------------------------------

def show_bytes(direction, name, data):
    dots = " ..." if len(data) > 48 else ""
    print(f"\n{direction} {name} ({len(data)} bytes)\n   {data[:48].hex(' ')}{dots}")


def show_report(body, full):
    topic_length = struct.unpack(">H", body[:2])[0]
    print("   topic:", body[2:2 + topic_length].decode())
    report = json.loads(body[2 + topic_length:])
    if full:
        print(json.dumps(report, indent=2))
        return
    for section, fields in report.items():
        names = list(fields) if isinstance(fields, dict) else [fields]
        print(f"   {section}: {len(names)} fields:", ", ".join(map(str, names[:8])),
              "..." if len(names) > 8 else "")


def test_decoder():
    cases = {"00": 0, "7f": 127, "80 01": 128, "90 4e": 10000, "ff ff ff 7f": 268_435_455}
    for encoded, expected in cases.items():
        source = iter(bytes.fromhex(encoded))
        actual = decode_remaining_length(lambda: next(source))
        if actual != expected:
            raise SystemExit(f"Decoder: {encoded} should be {expected}, got {actual}")
        if next(source, None) is not None:
            raise SystemExit(f"Decoder: {encoded} was not read to the end")
    source = iter(bytes.fromhex("80 80 80 80 01"))
    try:
        decode_remaining_length(lambda: next(source))
    except ValueError:
        print("Decoder: all 6 checks passed")
    else:
        raise SystemExit("Decoder: 80 80 80 80 01 is too long and should raise ValueError")


def run(ip, serial, full):
    with open_tls(ip, serial) as sock:
        print(f"Certificate OK: this is {serial}, signed by Bambu's CA")
        access_code = getpass.getpass("Access code (hidden): ").strip()

        login = connect_packet(access_code)
        sock.sendall(login)
        show_bytes("->", "CONNECT, code masked", login[:-len(access_code)] + b"*" * len(access_code))

        first_byte, body = read_packet(sock)
        show_bytes("<-", PACKET_NAMES.get(first_byte >> 4, "?"), body)
        if first_byte >> 4 != 2:
            raise SystemExit("Expected CONNACK first.")
        print("   login:", LOGIN_RESULTS.get(body[1], f"unknown result {body[1]}"))
        if body[1] != 0:
            return

        subscribe = subscribe_packet(f"device/{serial}/report")
        sock.sendall(subscribe)
        show_bytes("->", "SUBSCRIBE", subscribe)

        pushall = publish_packet(f"device/{serial}/request",
                                 {"pushing": {"sequence_id": "1", "command": "pushall"}})
        sock.sendall(pushall)
        show_bytes("->", "PUBLISH pushall", pushall)

        stop_at = time.monotonic() + WATCH_SECONDS
        try:
            while time.monotonic() < stop_at:
                first_byte, body = read_packet(sock)
                kind = first_byte >> 4  # the top 4 bits are the type, the low 4 are flags
                show_bytes("<-", PACKET_NAMES.get(kind, f"type {kind}"), body)
                if kind == 3:
                    show_report(body, full)
                elif kind == 9:
                    print("   subscription:", "refused" if body[2] == 0x80 else "accepted")
        except TimeoutError:
            print("\nNothing arrived for 10 seconds, so stopping.")
        sock.sendall(bytes([0xE0, 0x00]))  # DISCONNECT
        print("\n-> DISCONNECT. Done.")


def main():
    parser = argparse.ArgumentParser(description="Throwaway MQTT login test (read-only)")
    parser.add_argument("ip", nargs="?")
    parser.add_argument("serial", nargs="?")
    parser.add_argument("--test", action="store_true", help="only check the length decoder")
    parser.add_argument("--full", action="store_true", help="print whole reports")
    args = parser.parse_args()

    test_decoder()  # always first, so we never log in with a broken decoder
    if args.test:
        return
    if not (args.ip and args.serial):
        parser.error("the printer's IP address and serial number are required")
    try:
        run(args.ip, args.serial, args.full)
    except (OSError, ValueError) as error:
        raise SystemExit(f"Stopped: {error}")


if __name__ == "__main__":
    main()
