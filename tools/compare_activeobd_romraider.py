#!/usr/bin/env python3
"""Evidence-aware structural crosswalk: ActiveOBD 3.8.6 SSM2 vs RomRaider v370.

This is an offline analysis tool. It does not change runtime selection, polling,
endpoint routing, or decoder behavior. Address equality is a candidate relation,
not proof of semantic or ROM applicability.
"""

from __future__ import annotations

import argparse
import ast
import csv
import json
import re
from collections import Counter, defaultdict
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
ACTIVE_PATH = ROOT / "app/src/main/assets/activeobd_ssm2_catalog_3_8_6.json"
RR_PATH = ROOT / "app/src/main/assets/romraider_ssm.json"
ROM_IDS = ("52421A4007", "6202154007")


def parse_elm_aa(path: Path) -> tuple[str, str, bytes]:
    """Return (SSM ID, ROM ID, 96-byte capabilities) from captured indexed ELM AA text."""
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.startswith("AA\t"):
            continue
        response = line.split("\t", 1)[1]
        declared_length = int(response.split("|", 1)[0], 16)
        chunks = []
        for part in response.split("|"):
            if ":" in part:
                _, value = part.split(":", 1)
                chunks.append(value)
        # ELM indexed AA output may include trailing fixed-width padding after the
        # declared response length; the production parser drops that padding.
        raw = bytes.fromhex("".join(chunks))[:declared_length]
        if len(raw) < 9 or raw[0] not in (0xEA, 0xFF):
            raise ValueError(f"Unexpected AA response in {path}: {raw.hex()}")
        payload = raw[1:]
        ssm_id = payload[:3].hex().upper()
        rom_id = payload[3:8].hex().upper()
        caps = payload[8:]
        if len(caps) != 96:
            raise ValueError(f"Expected 96 capability bytes in {path}, got {len(caps)}")
        return ssm_id, rom_id, caps
    raise ValueError(f"No AA row in {path}")


def supported(caps: bytes, byte_index: int, bit_index: int) -> bool:
    if byte_index < 0:
        return True
    offset = byte_index - 8
    return 0 <= offset < len(caps) and ((caps[offset] >> bit_index) & 1) == 1


def rr_rows(rr: dict, rom: str, caps: bytes) -> list[dict]:
    """Mirror the current stock RomRaider availability rules, preserving endpoint targets."""
    rows: list[dict] = []
    available_ids: set[str] = set()
    for p in rr["params"]:
        target = p["t"]
        a = p.get("a") or [-1, 0, -1]
        addr, length, bit = a
        if target not in (1, 2, 3) or addr < 0 or not supported(caps, p.get("b", -1), p.get("cb", -1)):
            continue
        row = make_rr_row(p, "STD", addr, length, bit, target, "standard")
        rows.append(row)
        available_ids.add(p["id"])
    for p in rr["switches"]:
        target = p["t"]
        if target not in (1, 2, 3) or not supported(caps, p.get("b", -1), p["bit"]):
            continue
        rows.append(make_rr_row(p, "SWITCH", p["a"], 1, p["bit"], target, "switch"))
        available_ids.add(p["id"])
    for p in rr["params"]:
        a = p.get("a") or [-1, 0, -1]
        if p["t"] in (1, 2, 3) and a[0] < 0 and all(dep in available_ids for dep in p.get("dep", [])):
            rows.append(make_rr_row(p, "CALCULATED", -1, 0, -1, p["t"], "calculated"))
    for p in rr["ecuparams"]:
        if rom not in p.get("r", {}):
            continue
        addr, length, bit = p["r"][rom]
        rows.append(make_rr_row(p, "EXT", addr, length, bit, p["t"], "rom-extended"))
    return rows


def rr_global_rows(rr: dict) -> list[dict]:
    """All bundled base definitions, before ROM capability filtering."""
    rows: list[dict] = []
    for p in rr["params"]:
        addr, length, bit = p.get("a") or [-1, 0, -1]
        if addr >= 0:
            rows.append(make_rr_row(p, "STD", addr, length, bit, p["t"], "global-standard"))
    for p in rr["switches"]:
        rows.append(make_rr_row(p, "SWITCH", p["a"], 1, p["bit"], p["t"], "global-switch"))
    return rows


def make_rr_row(p: dict, kind: str, addr: int, length: int, bit: int, target: int, scope: str) -> dict:
    conversions = p.get("c", [])
    typed = next((c[3] for c in conversions if len(c) > 3 and c[3]), "")
    storage = (conversions[0][3] if conversions and len(conversions[0]) > 3 else "") or typed
    size = 4 if storage == "float" and 1 <= length <= 3 else length
    more = [byte for item in p.get("aa", []) for byte in range(item[0], item[0] + item[1])]
    return {
        "id": p["id"], "kind": kind, "target": target, "name": p.get("n", ""),
        "address": addr, "length": length, "bit": bit,
        "addresses": list(range(addr, addr + max(size, 0))) if addr >= 0 else [],
        "extra_addresses": more,
        "units": conversions[0][0] if conversions else "",
        "formula": conversions[0][1] if conversions else "",
        "conversions": conversions,
        "storage": storage,
        "cap_byte": p.get("b", -1),
        "cap_bit": p.get("cb", p.get("bit", -1)),
        "dependencies": p.get("dep", []), "scope": scope,
    }


def safe_eval(expr: str, x: float) -> float | None:
    try:
        node = ast.parse(expr, mode="eval")
        def ev(n):
            if isinstance(n, ast.Expression): return ev(n.body)
            if isinstance(n, ast.Constant) and isinstance(n.value, (int, float)): return float(n.value)
            if isinstance(n, ast.Name) and n.id == "x": return float(x)
            if isinstance(n, ast.UnaryOp) and isinstance(n.op, ast.USub): return -ev(n.operand)
            if isinstance(n, ast.UnaryOp) and isinstance(n.op, ast.UAdd): return ev(n.operand)
            if isinstance(n, ast.BinOp):
                a, b = ev(n.left), ev(n.right)
                if isinstance(n.op, ast.Add): return a + b
                if isinstance(n.op, ast.Sub): return a - b
                if isinstance(n.op, ast.Mult): return a * b
                if isinstance(n.op, ast.Div): return a / b
            raise ValueError("unsupported expression")
        return ev(node)
    except Exception:
        return None


def active_formula_expression(formula: str) -> str | None:
    f = formula.strip()
    if not f:
        return None
    if f.startswith("-"):
        # ActiveOBD's negative-prefix form is a shifted x, then any following
        # scale terms: -128/128*100 means (x-128)/128*100, not x-100.
        return "(x" + f + ")" if "/" not in f and "*" not in f else "(x" + f.split("/", 1)[0].split("*", 1)[0] + ")" + f[len(f.split("/", 1)[0].split("*", 1)[0]):]
    if f.startswith("+"):
        return "x" + f
    if f[0] in "*/":
        return "x" + f
    return None


def formulas_equivalent(active_formula: str, rr_conversions: list, active_unit: str) -> tuple[str, str]:
    expr = active_formula_expression(active_formula)
    if expr is None:
        return "NOT_EVALUATED", "ActiveOBD formula syntax not normalized"
    samples = range(256)
    matches = []
    for conv in rr_conversions:
        rr_unit, rr_formula = conv[0], conv[1]
        # Unit labels are not universally standardized; report arithmetic separately.
        same = True
        for x in samples:
            av, rv = safe_eval(expr, x), safe_eval(rr_formula, x)
            if av is None or rv is None or abs(av - rv) > 1e-9 * max(1.0, abs(av or 0), abs(rv or 0)):
                same = False
                break
        if same:
            matches.append(rr_unit)
    if matches:
        return "ALGEBRAIC_MATCH", "matching RomRaider conversion unit(s): " + ", ".join(matches)
    return "NO_MATCH", "no algebraically equivalent RomRaider conversion among listed conversions"


def unit_relation(active_unit: str, rr_unit: str) -> str:
    if active_unit == "<MISSING>" or not active_unit.strip() or not rr_unit.strip():
        return "UNIT_MISSING_OR_EMPTY"
    return "LITERAL_UNIT_MATCH" if active_unit.strip().casefold() == rr_unit.strip().casefold() else "UNIT_LABEL_DIFFERS"


def active_rows(path: Path) -> list[dict]:
    obj = json.loads(path.read_text(encoding="utf-8"))
    rows = []
    for key, p in obj.items():
        s = p["SSM2"]
        rows.append({
            "record": int(key), "title": p.get("title", ""), "alias": p.get("alias", ""),
            "exportable": p.get("exportable", False), "value_type": p.get("valueType", ""),
            "unit": p.get("unitLabel", "<MISSING>"), "precision": p.get("decimalPrec", 0),
            "diesel": p.get("diesel", "<MISSING>"), "address": int(s["ecuReg"], 16),
            "address_hex": s["ecuReg"].upper(), "rsize": s["rsize"], "bytenr": s["bytenr"],
            "bitnr": s["bitnr"], "formula": s["formula"],
        })
    return rows


def compare(active: list[dict], rr_rows_for_rom: list[dict], rom: str, caps: bytes | None = None) -> list[dict]:
    out = []
    for a in active:
        for r in rr_rows_for_rom:
            if r["target"] not in (1, 2, 3):
                continue
            addrs = set(r["addresses"] + r["extra_addresses"])
            if not addrs or a["address"] not in addrs:
                continue
            relation = "EXACT_START" if a["address"] == r["address"] else "EXACT_COMPONENT"
            byte_match = a["bytenr"] + 7 == r["cap_byte"]
            bit_match = a["bitnr"] - 1 == r["cap_bit"]
            selector_relation = "EXACT_BYTE_AND_BIT" if byte_match and bit_match else "BYTE_ONLY" if byte_match else "BIT_ONLY" if bit_match else "NO_SELECTOR_MATCH"
            fstatus, fdetail = formulas_equivalent(a["formula"], r["conversions"], a["unit"])
            out.append({
                "rom": rom, "active_record": a["record"], "active_title": a["title"],
                "active_alias": a["alias"], "active_address": a["address_hex"],
                "active_unit": a["unit"], "active_formula": a["formula"],
                "active_rsize": a["rsize"], "active_bytenr": a["bytenr"], "active_bitnr": a["bitnr"],
                "rr_id": r["id"], "rr_name": r["name"], "rr_kind": r["kind"],
                "rr_target": r["target"], "rr_scope": r["scope"],
                "rr_address": f'{r["address"]:06X}' if r["address"] >= 0 else "",
                "rr_length": r["length"], "rr_bit": r["bit"], "rr_units": r["units"],
                "rr_cap_byte": r["cap_byte"], "rr_cap_bit": r["cap_bit"],
                "selector_relation": selector_relation,
                "capability_bit_value": supported(caps, r["cap_byte"], r["cap_bit"]) if caps is not None and r["cap_byte"] >= 0 else "N/A",
                "rr_formula": r["formula"], "rr_storage": r["storage"],
                "rr_dependencies": ";".join(r["dependencies"]), "address_relation": relation,
                "unit_relation": unit_relation(a["unit"], r["units"]),
                "formula_relation": fstatus, "formula_note": fdetail,
                "assessment": "ADDRESS_CANDIDATE_ONLY",
            })
    return out


def write_csv(path: Path, rows: list[dict]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fields = list(rows[0]) if rows else ["empty"]
    with path.open("w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        w.writerows(rows)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", type=Path, default=ROOT / "docs/reports/activeobd-romraider")
    args = ap.parse_args()
    rr = json.loads(RR_PATH.read_text(encoding="utf-8"))
    active = active_rows(ACTIVE_PATH)
    global_matches = compare(active, rr_global_rows(rr), "GLOBAL")
    write_csv(args.out / "global-base-candidates.csv", global_matches)
    global_counts = Counter(m["active_record"] for m in global_matches)
    exact_start_records = {m["active_record"] for m in global_matches if m["address_relation"] == "EXACT_START"}
    component_records = {m["active_record"] for m in global_matches if m["address_relation"] == "EXACT_COMPONENT"}
    global_inventory = [{
        "active_record": a["record"], "title": a["title"], "address": a["address_hex"],
        "unit": a["unit"], "formula": a["formula"], "rsize": a["rsize"],
        "bytenr": a["bytenr"], "bitnr": a["bitnr"],
        "rr_candidate_count": global_counts[a["record"]],
        "address_status": "NO_ADDRESS_CANDIDATE" if global_counts[a["record"]] == 0 else "MULTIPLE_CANDIDATES" if global_counts[a["record"]] > 1 else "ONE_CANDIDATE",
    } for a in active]
    write_csv(args.out / "global-descriptor-inventory.csv", global_inventory)
    write_csv(args.out / "global-unmatched-active.csv", [x for x in global_inventory if x["rr_candidate_count"] == 0])
    all_matches = []
    summaries = []
    capability_by_rom: dict[str, bytes] = {}
    selector_states_by_rom: dict[str, dict[int, bool]] = {}
    for rom in ROM_IDS:
        fixture = ROOT / "app/src/test/resources/elm" / ("52421A4007-can-2026-12-05.tsv" if rom == "52421A4007" else "6202154007-aa-2026-12-21.tsv")
        ssm, captured_rom, caps = parse_elm_aa(fixture)
        if captured_rom != rom:
            raise ValueError(f"fixture ROM mismatch: expected {rom}, got {captured_rom}")
        capability_by_rom[rom] = caps
        global_eval = compare(active, rr_global_rows(rr), rom, caps)
        write_csv(args.out / f"{rom}-global-capability-evaluation.csv", global_eval)
        exact_selector = [m for m in global_eval if m["selector_relation"] == "EXACT_BYTE_AND_BIT"]
        selector_records = defaultdict(set)
        selector_states_by_rom[rom] = {}
        for row in exact_selector:
            selector_records[row["capability_bit_value"]].add(row["active_record"])
            selector_states_by_rom[rom][row["active_record"]] = row["capability_bit_value"]
        rr_available = rr_rows(rr, rom, caps)
        matches = compare(active, rr_available, rom, caps)
        all_matches.extend(matches)
        match_counts = Counter(m["active_record"] for m in matches)
        inventory = []
        for a in active:
            count = match_counts[a["record"]]
            global_count = global_counts[a["record"]]
            inventory.append({
                "rom": rom, "active_record": a["record"], "title": a["title"],
                "address": a["address_hex"], "unit": a["unit"], "formula": a["formula"],
                "rsize": a["rsize"], "bytenr": a["bytenr"], "bitnr": a["bitnr"],
                "rr_candidate_count": count,
                "address_status": "NO_ADDRESS_CANDIDATE" if count == 0 else "MULTIPLE_CANDIDATES" if count > 1 else "ONE_CANDIDATE",
                "global_base_candidate_count": global_count,
                "availability_status": "NO_GLOBAL_BASE_CANDIDATE" if global_count == 0 else "AVAILABLE_IN_ROMRAIDER" if count else "NOT_AVAILABLE_UNDER_CAPTURED_ROM_CAPABILITIES",
            })
        write_csv(args.out / f"{rom}-descriptor-inventory.csv", inventory)
        write_csv(args.out / f"{rom}-unmatched-active.csv", [x for x in inventory if x["rr_candidate_count"] == 0])
        by_endpoint = {}
        for target, label in ((1, "ECU"), (2, "TCU"), (3, "SHARED_READ_BY_ECU")):
            subset = [m for m in matches if m["rr_target"] == target]
            by_endpoint[label] = {
                "candidate_rows": len(subset),
                "active_records_with_candidate": len({m["active_record"] for m in subset}),
                "rr_definition_ids": len({m["rr_id"] for m in subset}),
                "algebraic_matches": sum(m["formula_relation"] == "ALGEBRAIC_MATCH" for m in subset),
            }
        summaries.append({
            "rom": rom, "ssm_id": ssm, "capability_bytes": len(caps),
            "active_descriptors": len(active), "romraider_available_rows": len(rr_available),
            "romraider_rows_by_scope": dict(Counter(r["scope"] for r in rr_available)),
            "romraider_rows_by_target": dict(Counter(str(r["target"]) for r in rr_available)),
            "matched_active_records": len({m["active_record"] for m in matches}),
            "unmatched_active_records": len(active) - len({m["active_record"] for m in matches}),
            "active_records_with_multiple_candidates": sum(1 for n in match_counts.values() if n > 1),
            "candidate_rows": len(matches), "endpoint": by_endpoint,
            "address_relation_counts": dict(Counter(m["address_relation"] for m in matches)),
            "unit_relation_counts": dict(Counter(m["unit_relation"] for m in matches)),
            "formula_relation_counts": dict(Counter(m["formula_relation"] for m in matches)),
            "selector_relation_counts": dict(Counter(m["selector_relation"] for m in matches)),
            "true_capability_bits_on_candidates": sum(m["capability_bit_value"] is True for m in matches),
            "global_selector_evaluation": {
                "candidate_rows_with_exact_selector": len(exact_selector),
                "active_records_with_exact_selector": len({m["active_record"] for m in exact_selector}),
                "active_records_flag_true": len(selector_records[True]),
                "active_records_flag_false": len(selector_records[False]),
                "active_records_flag_unknown": len(selector_records["N/A"]),
            },
            "rom_extended_definition_count": sum(1 for row in rr_available if row["scope"] == "rom-extended"),
            "active_descriptors_matching_rom_extended": sum(1 for m in matches if m["rr_scope"] == "rom-extended"),
        })
        write_csv(args.out / f"{rom}-candidates.csv", matches)
    write_csv(args.out / "all-rom-candidates.csv", all_matches)
    cap_a, cap_b = capability_by_rom[ROM_IDS[0]], capability_by_rom[ROM_IDS[1]]
    differing_bytes = [i for i, (a, b) in enumerate(zip(cap_a, cap_b)) if a != b]
    differing_bits = sum((a ^ b).bit_count() for a, b in zip(cap_a, cap_b))
    states_a, states_b = selector_states_by_rom[ROM_IDS[0]], selector_states_by_rom[ROM_IDS[1]]
    common_state_ids = set(states_a) & set(states_b)
    changed_state_ids = sorted(i for i in common_state_ids if states_a[i] != states_b[i])
    (args.out / "summary.json").write_text(json.dumps({
        "scope": "ActiveOBD 3.8.6 SSM2 descriptors vs stock RomRaider v370 definitions",
        "active_sha256": "20981d6c8a0b9f847972ae186b2a2b7224d0ab5ba7e9cdb822050005820c2214",
        "romraider_sha256": "ECBCDD3C60D3FE7B7688C65850778C4F10FFCE9F93C88BB847ED7D0FBD185FFE",
        "method": "Exact ActiveOBD ecuReg membership in RomRaider byte-address set; endpoint target retained; capability filtering mirrored from EcuInit.supports; exact-ROM ecuparams only. Formula equivalence is a static arithmetic comparison of prefix-normalized ActiveOBD formula strings and RomRaider conversions, not proof of ActiveOBD runtime formula execution.",
        "global_base": {
            "romraider_rows": len(rr_global_rows(rr)),
            "active_records_with_candidate": len(set(global_counts) - {k for k, v in global_counts.items() if v == 0}),
            "unmatched_active_records": len(active) - len(set(global_counts)),
            "candidate_rows": len(global_matches),
            "candidate_rows_by_kind": dict(Counter(m["rr_kind"] for m in global_matches)),
            "candidate_rows_by_target": dict(Counter(str(m["rr_target"]) for m in global_matches)),
            "multiple_candidate_records": {str(k): v for k, v in global_counts.items() if v > 1},
            "address_relation_counts": dict(Counter(m["address_relation"] for m in global_matches)),
            "formula_relation_counts": dict(Counter(m["formula_relation"] for m in global_matches)),
            "selector_relation_counts": dict(Counter(m["selector_relation"] for m in global_matches)),
            "active_records_with_exact_start": len(exact_start_records),
            "active_records_with_component_overlap": len(component_records),
            "candidate_pairs_with_rsize_equal_rr_length": sum(int(m["active_rsize"]) == int(m["rr_length"]) for m in global_matches),
            "active_records_without_exact_selector": sorted({m["active_record"] for m in global_matches if m["selector_relation"] != "EXACT_BYTE_AND_BIT"}),
            "unit_relation_counts": dict(Counter(m["unit_relation"] for m in global_matches)),
        },
        "capability_comparison": {
            "rom_a": ROM_IDS[0], "rom_b": ROM_IDS[1], "byte_count": len(cap_a),
            "differing_byte_count": len(differing_bytes), "differing_bit_count": differing_bits,
            "differing_byte_offsets_from_zero": differing_bytes,
        },
        "active_selector_state_comparison": {
            "common_active_records": len(common_state_ids),
            "changed_active_records": changed_state_ids,
            "unchanged_active_records": len(common_state_ids) - len(changed_state_ids),
        },
        "roms": summaries,
    }, indent=2), encoding="utf-8")
    print(json.dumps({"active_count": len(active), "roms": summaries, "out": str(args.out)}, indent=2))


if __name__ == "__main__":
    main()
