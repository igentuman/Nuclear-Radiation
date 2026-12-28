#!/usr/bin/env python3
"""Generates the GameTest structure used by every nr_gametest test.

Output: src/gametest/resources/data/nr_gametest/structure/platform.nbt
Layout: 11 x 7 x 11 (x, y, z). y=0 is a white_concrete floor (no shielding/radiation binding),
everything above is explicit air so leftovers from a previous test at the same grid slot are wiped.

Re-run only if the layout or Minecraft data version changes:
    python3 src/gametest/tools/gen_platform_structure.py
"""
import gzip
import io
import os
import struct

DATA_VERSION = 4790  # Minecraft 26.1.2 "world_version"
SIZE = (11, 7, 11)
FLOOR = "minecraft:white_concrete"

TAG_END, TAG_INT, TAG_STRING, TAG_LIST, TAG_COMPOUND = 0, 3, 8, 9, 10


def w_name(buf, name):
    data = name.encode("utf-8")
    buf.write(struct.pack(">H", len(data)))
    buf.write(data)


def w_payload(buf, tag, value):
    if tag == TAG_INT:
        buf.write(struct.pack(">i", value))
    elif tag == TAG_STRING:
        w_name(buf, value)
    elif tag == TAG_LIST:
        elem_tag, items = value
        buf.write(struct.pack(">bi", elem_tag if items else TAG_END, len(items)))
        for item in items:
            w_payload(buf, elem_tag, item)
    elif tag == TAG_COMPOUND:
        for key, (t, v) in value.items():
            buf.write(struct.pack(">b", t))
            w_name(buf, key)
            w_payload(buf, t, v)
        buf.write(struct.pack(">b", TAG_END))
    else:
        raise ValueError(tag)


def int_list(values):
    return (TAG_LIST, (TAG_INT, list(values)))


def main():
    sx, sy, sz = SIZE
    palette = [
        {"Name": (TAG_STRING, FLOOR)},
        {"Name": (TAG_STRING, "minecraft:air")},
    ]
    blocks = []
    for y in range(sy):
        for z in range(sz):
            for x in range(sx):
                blocks.append({
                    "pos": int_list((x, y, z)),
                    "state": (TAG_INT, 0 if y == 0 else 1),
                })
    root = {
        "DataVersion": (TAG_INT, DATA_VERSION),
        "size": int_list(SIZE),
        "palette": (TAG_LIST, (TAG_COMPOUND, palette)),
        "blocks": (TAG_LIST, (TAG_COMPOUND, blocks)),
        "entities": (TAG_LIST, (TAG_COMPOUND, [])),
    }
    raw = io.BytesIO()
    raw.write(struct.pack(">b", TAG_COMPOUND))
    w_name(raw, "")
    w_payload(raw, TAG_COMPOUND, root)

    here = os.path.dirname(os.path.abspath(__file__))
    out = os.path.join(here, "..", "resources", "data", "nr_gametest", "structure", "platform.nbt")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with gzip.open(out, "wb") as f:
        f.write(raw.getvalue())
    print("wrote", os.path.normpath(out))


if __name__ == "__main__":
    main()
