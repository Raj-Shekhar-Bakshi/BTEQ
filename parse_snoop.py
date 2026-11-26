#!/usr/bin/env python3
"""
Parse an Android btsnoop_hci.log and print the Bluetrum (ZEB-WHP) frames
carried over RFCOMM/SPP. No dependencies.

Usage:
    python parse_snoop.py btsnoop_hci.log            # all frames
    python parse_snoop.py btsnoop_hci.log --tx       # only app -> headphone
"""
import struct
import sys

CMD_NAMES = {
    0x00: "VERSION", 0x01: "PAIRING", 0x02: "PLAY_STATUS", 0x03: "AUTO_SHUTDOWN",
    0x04: "DEVICE_INFO", 0x06: "BATTERY", 0x07: "WORK_MODE", 0x08: "CALL_STATUS",
    0x09: "VOLUME", 0x0A: "ANC", 0x0B: "EAR_STATUS", 0x0C: "LANGUAGE",
    0x0D: "TOUCH_SENS", 0x0E: "FACTORY_RESET(!)", 0x0F: "FIND_DEVICE",
    0x20: "EQ", 0x22: "KEY", 0x2B: "VOICE_PROMPT", 0x2D: "BT_NAME",
}
TYPES = {1: "REQ", 2: "RESP", 3: "NOTIF"}
BANDS = ["31", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"]


def records(path):
    """Yield (seconds_since_first, is_tx, packet_type, payload)."""
    with open(path, "rb") as f:
        hdr = f.read(16)
        if hdr[:8] != b"btsnoop\0":
            sys.exit("Not a btsnoop file")
        datalink = struct.unpack(">I", hdr[12:16])[0]  # 1001 = raw HCI, 1002 = H4
        t0 = None
        while True:
            rh = f.read(24)
            if len(rh) < 24:
                break
            _orig, incl, flags, _drops, ts = struct.unpack(">IIIIQ", rh)
            data = f.read(incl)
            if t0 is None:
                t0 = ts
            tx = (flags & 1) == 0  # bit0: 0 = sent by host, 1 = received
            if datalink == 1002:
                if not data:
                    continue
                ptype, body = data[0], data[1:]
            else:
                ptype, body = (2 if not (flags & 2) else 0), data
            yield (ts - t0) / 1e6, tx, ptype, body


def l2cap_packets(path):
    """Reassemble ACL fragments into L2CAP packets: (t, tx, cid, payload)."""
    pending = {}
    for t, tx, ptype, p in records(path):
        if ptype != 2 or len(p) < 4:  # 2 = ACL data
            continue
        h, ln = struct.unpack("<HH", p[:4])
        handle, pb = h & 0x0FFF, (h >> 12) & 3
        chunk = p[4:4 + ln]
        key = (handle, tx)
        if pb in (0, 2):  # start of an L2CAP packet
            if len(chunk) < 4:
                continue
            l2len, cid = struct.unpack("<HH", chunk[:4])
            pending[key] = [l2len, cid, bytearray(chunk[4:]), t]
        elif pb == 1 and key in pending:  # continuation
            pending[key][2] += chunk
        else:
            continue
        l2len, cid, buf, t_start = pending[key]
        if len(buf) >= l2len:
            del pending[key]
            yield t_start, tx, cid, bytes(buf[:l2len])


def rfcomm_data(path):
    """Yield (t, tx, dlci, data) for RFCOMM UIH frames."""
    for t, tx, cid, d in l2cap_packets(path):
        if cid < 0x40 or len(d) < 4:  # dynamic channels only
            continue
        addr, ctrl = d[0], d[1]
        if (ctrl & 0xEF) != 0xEF or not (addr & 1):  # UIH only
            continue
        b = d[2]
        if b & 1:
            ln, off = b >> 1, 3
        else:
            ln, off = (b >> 1) | (d[3] << 7), 4
        if off + ln + 1 != len(d):  # must match length + FCS exactly
            continue
        info = d[off:off + ln]
        dlci = addr >> 2
        if dlci == 0:  # multiplexer control channel
            continue
        if ctrl & 0x10 and info:  # credit-based flow control byte
            info = info[1:]
        if info:
            yield t, tx, dlci, info


def parse_frames(buf):
    """Pull complete 5-byte-header Bluetrum frames out of a byte buffer."""
    out = []
    while len(buf) >= 5:
        b0, cmd, typ, frag, n = buf[:5]
        if typ not in TYPES or n > 250:
            del buf[0]  # resync
            continue
        if len(buf) < 5 + n:
            break
        out.append((b0, cmd, typ, frag, bytes(buf[5:5 + n])))
        del buf[:5 + n]
    return out


def show(t, tx, f):
    b0, cmd, typ, frag, pl = f
    name = CMD_NAMES.get(cmd, f"0x{cmd:02X}")
    arrow = "APP->HP" if tx else "HP->APP"
    print(f"{t:8.3f}s {arrow} {TYPES[typ]:5} {name:16} b0=0x{b0:02X} "
          f"frag=0x{frag:02X} len={len(pl):2} {pl.hex(' ')}")
    if cmd == 0x20 and typ == 1 and frag == 0 and len(pl) >= 2:
        gains = [x - 256 if x > 127 else x for x in pl[2:]]
        print(f"{'':9} EQ bands={pl[0]} mode=0x{pl[1]:02X} gains(dB): "
              + ", ".join(f"{BANDS[i]}={g:+d}" for i, g in enumerate(gains[:10])))


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    path = sys.argv[1]
    tx_only = "--tx" in sys.argv
    raw_mode = "--raw" in sys.argv

    if raw_mode:
        for t, tx, dlci, info in rfcomm_data(path):
            if tx_only and not tx:
                continue
            arrow = "APP->HP" if tx else "HP->APP"
            print(f"{t:8.3f}s {arrow} dlci={dlci:2} len={len(info):3} {info.hex(' ')}")
        return

    bufs = {}
    for t, tx, dlci, info in rfcomm_data(path):
        if tx_only and not tx:
            continue
        buf = bufs.setdefault((dlci, tx), bytearray())
        buf += info
        for fr in parse_frames(buf):
            show(t, tx, fr)


if __name__ == "__main__":
    main()