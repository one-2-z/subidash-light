from __future__ import annotations
import argparse, hashlib, json, re
from pathlib import Path

SOURCE_BINARY_SHA256 = "e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc"
FIELD_OFFSETS = {0x33: "formulaText", 0x37: "byteIdxRaw", 0x3B: "bitIdxRaw", 0x3F: "shortName", 0x43: "longName", 0x47: "unitType"}

def extract(source: Path) -> dict:
    raw = source.read_bytes()
    lines = raw.decode("utf-8").splitlines()
    starts = [i for i, line in enumerate(lines) if re.search(r"\bbl\s+#0x5a8630\b", line)]
    records = []
    for pos, start in enumerate(starts):
        end = starts[pos + 1] if pos + 1 < len(starts) else len(lines)
        block = lines[start:end]
        site_match = re.match(r"\s*([0-9a-fA-F]+)", block[0])
        if not site_match:
            raise ValueError(f"Missing allocation address at listing line {start + 1}")
        site = int(site_match.group(1), 16)
        object_reg = None
        for line in block[1:12]:
            m = re.search(r"\bmov\s+(r\d+),\s*r0\b", line)
            if m:
                object_reg = m.group(1)
                break
        if object_reg is None:
            raise ValueError(f"Cannot identify AA object register at 0x{site:x}")

        constants: dict[str, int] = {}
        strings: dict[str, str] = {}
        enums: dict[str, str] = {}
        record = {"allocationSite": f"0x{site:08X}", "endpoint": "UNASSIGNED", "pollable": False}
        for line in block:
            store = re.search(r"\bstr\s+(r\d+),\s*\[" + object_reg + r",\s*#(0x[0-9a-fA-F]+)\]", line)
            if store:
                reg, offset = store.group(1), int(store.group(2), 16)
                field = FIELD_OFFSETS.get(offset)
                if field:
                    value = strings.get(reg) if field in ("formulaText", "shortName", "longName") else enums.get(reg) if field == "unitType" else constants.get(reg)
                    record[field] = value

            enum_match = re.search(r"UNIT_SYSTEM_VALUE_TYPE_([A-Z_]+)", line)
            dest_match = re.match(r"\s*[0-9a-fA-F]+\s+(\w+)\s+(r\d+),", line)
            if dest_match:
                op, dest = dest_match.groups()
                if op in ("mov", "movw"):
                    imm = re.search(r"#(0x[0-9a-fA-F]+|\d+)\b", line)
                    if imm:
                        constants[dest] = int(imm.group(1), 0)
                        strings.pop(dest, None); enums.pop(dest, None)
                    else:
                        constants.pop(dest, None); strings.pop(dest, None); enums.pop(dest, None)
                elif op == "mvn":
                    imm = re.search(r"#(0x[0-9a-fA-F]+|\d+)\b", line)
                    if imm:
                        constants[dest] = (~int(imm.group(1), 0)) & 0xFFFFFFFF
                    else:
                        constants.pop(dest, None)
                    strings.pop(dest, None); enums.pop(dest, None)
                elif op == "ldr":
                    sm = re.search(r"String: (.*)$", line)
                    if sm:
                        strings[dest] = sm.group(1)
                        constants.pop(dest, None); enums.pop(dest, None)
                    elif enum_match:
                        enums[dest] = enum_match.group(1)
                        constants.pop(dest, None); strings.pop(dest, None)
                    else:
                        constants.pop(dest, None); strings.pop(dest, None); enums.pop(dest, None)
                elif op not in ("str", "strb", "strh", "stm", "push", "pop", "vstr", "cmp", "tst", "b", "bl", "bx", "blx"):
                    constants.pop(dest, None); strings.pop(dest, None); enums.pop(dest, None)

        required = ("formulaText", "byteIdxRaw", "bitIdxRaw", "shortName", "longName")
        missing = [key for key in required if key not in record or record[key] is None]
        if missing:
            raise ValueError(f"Incomplete AA record 0x{site:x}: {missing}")
        records.append(record)

    if len(records) != 52 or len({r["allocationSite"] for r in records}) != 52:
        raise ValueError(f"Expected 52 unique AA allocations, got {len(records)}")
    return {
        "schemaVersion": 1,
        "source": "ActiveOBD 3.8.6 ARM32 Dart AOT static reconstruction",
        "sourceBinarySha256": SOURCE_BINARY_SHA256,
        "sourceListing": source.name,
        "sourceListingSha256": hashlib.sha256(raw).hexdigest(),
        "builderAddress": "0x0036E544",
        "recordCount": len(records),
        "semantics": "Raw AA builder metadata only. Formula strings are inert; byte/bit indices are preserved without normalization. Endpoint, applicability, request mapping and poll eligibility are unknown.",
        "records": records,
    }

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    catalog = extract(args.source)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {catalog['recordCount']} AA rows to {args.output}")
    print(f"Listing SHA-256: {catalog['sourceListingSha256']}")

