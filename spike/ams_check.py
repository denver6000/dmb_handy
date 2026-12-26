"""THROWAWAY SPIKE: which filament details does the P1S send?

Read-only: it asks for the status once. It changes nothing on the printer. Close the app first.
Spool ID numbers are left out of the output.

    python spike/ams_check.py <ip> <serial>
"""
import argparse
import getpass

from ftps_gcode import MQTT_PORT, current_print, open_tls, tls_context


def as_number(value, base=10):
    try:
        return int(str(value), base)
    except ValueError:
        return None


def describe(slot):
    if not slot.get("tray_type"):
        return "empty, or no filament set"
    return (f"{slot['tray_type']:<6} colour #{slot.get('tray_color', '?')[:6]}  "
            f"remain={slot.get('remain', '(not sent)')}  brand={slot.get('tray_sub_brands') or '-'}")


def show(status):
    print("gcode_state =", status.get("gcode_state", "(not sent)"))
    ams = status.get("ams") or {}
    units = ams.get("ams") or []
    now = as_number(ams.get("tray_now"))
    print(f"AMS units: {len(units)}   tray_now = {ams.get('tray_now', '(not sent)')}")
    for unit in units:
        unit_id = as_number(unit.get("id")) or 0
        print(f"\nAMS {unit_id + 1}: humidity={unit.get('humidity', '?')} temp={unit.get('temp', '?')}")
        for slot in unit.get("tray", []):
            slot_id = as_number(slot.get("id")) or 0
            print(f"  slot {slot_id + 1}: {describe(slot)}{'   <- in use' if now == unit_id * 4 + slot_id else ''}")

    outside = status.get("vt_tray") or status.get("vir_slot") or []
    for slot in outside if isinstance(outside, list) else [outside]:
        print(f"\nOutside spool: {describe(slot)}{'   <- in use' if now == 254 else ''}")
    if not units and not outside:
        print("\nThe printer sent no filament details.")


def main():
    parser = argparse.ArgumentParser(description="Throwaway filament check (read-only)")
    parser.add_argument("ip")
    parser.add_argument("serial")
    args = parser.parse_args()
    try:
        with open_tls(tls_context(), args.ip, MQTT_PORT, args.serial) as mqtt:
            print(f"Certificate OK: this is {args.serial}")
            access_code = getpass.getpass("Access code (hidden): ").strip()
            if not access_code or not access_code.isprintable():
                raise SystemExit("Stopped: no usable access code.")
            show(current_print(mqtt, args.serial, access_code, ["gcode_state", "ams"], ["vt_tray", "vir_slot"]))
    except (OSError, ValueError) as error:
        raise SystemExit(f"\nStopped: {type(error).__name__}: {error}")


if __name__ == "__main__":
    main()
