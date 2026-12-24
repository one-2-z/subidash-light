"""OBDb signalset -> compact tables (CSV + JSON + Markdown) with the source and licence on every file.

  python -I obdb_extract.py <default.json> <out dir> [<repo url>] [<commit>]
"""
import collections
import csv
import io
import json
import os
import sys

for _i in range(1, len(sys.argv)):
    if sys.argv[_i] == "--model":
        MODEL = sys.argv[_i + 1]
        break
else:
    MODEL = "subaru_legacy"
NOTICE = ("Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy "
          "repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). "
          "Derived here: converted to tables, nothing added. Share alike with attribution.")


def num(v):
    return "" if v is None else v


def main():
    src, out = sys.argv[1], sys.argv[2]
    repo = sys.argv[3] if len(sys.argv) > 3 else "https://github.com/OBDb/Subaru-Legacy"
    commit = sys.argv[4] if len(sys.argv) > 4 else ""
    d = json.load(io.open(src, encoding="utf-8"))
    os.makedirs(out, exist_ok=True)
    rows = []
    for c in d.get("commands", []):
        cmd = c.get("cmd", {})
        mode = "".join(cmd.keys()) if isinstance(cmd, dict) else ""
        pid = "".join(cmd.values()) if isinstance(cmd, dict) else str(cmd)
        f = c.get("dbgfilter") or {}
        year = ";".join(filter(None, [
            "from %s" % f["from"] if "from" in f else "", "to %s" % f["to"] if "to" in f else "",
            "only " + ",".join(map(str, f["years"])) if "years" in f else ""]))
        for s in c.get("signals", []):
            fmt = s.get("fmt", {})
            rows.append({
                "tx": c.get("hdr", ""), "rx": c.get("rax", c.get("hdr", "")[:2] + "8"),
                "mode": mode, "pid": pid, "request": (mode + " " + pid).strip(),
                "freq_s": c.get("freq", ""), "timeout": c.get("tmo", ""),
                "years": year, "debug_only": "yes" if c.get("dbg") else "",
                "id": s.get("id", ""), "name": s.get("name", ""), "group": s.get("path", ""),
                "metric": s.get("suggestedMetric", ""),
                "bix": num(fmt.get("bix", 0)), "bits": num(fmt.get("len")),
                "signed": "yes" if fmt.get("sign") else "",
                "mul": num(fmt.get("mul")), "div": num(fmt.get("div")), "add": num(fmt.get("add")),
                "min": num(fmt.get("min")), "max": num(fmt.get("max")), "unit": fmt.get("unit", ""),
                "nullmin": num(fmt.get("nullmin")), "map": json.dumps(fmt["map"]) if "map" in fmt else "",
                "fmt_other": json.dumps({k: v for k, v in fmt.items() if k not in (
                    "bix", "len", "sign", "mul", "div", "add", "min", "max", "unit", "nullmin", "map")}),
                "signal_other": json.dumps({k: v for k, v in s.items() if k not in ("id", "name", "path", "fmt", "suggestedMetric")}),
            })
    fields = ["tx", "rx", "mode", "pid", "request", "freq_s", "timeout", "years", "debug_only", "id", "name", "group",
              "metric", "bix", "bits", "signed", "mul", "div", "add", "min", "max", "unit", "nullmin", "map",
              "fmt_other", "signal_other"]
    with io.open(os.path.join(out, "obdb_%s_signals.csv" % MODEL), "w", encoding="utf-8", newline="") as w:
        wr = csv.DictWriter(w, fieldnames=fields)
        wr.writeheader()
        wr.writerows(rows)
    with io.open(os.path.join(out, "obdb_%s_signals.json" % MODEL), "w", encoding="utf-8") as w:
        json.dump({"source": repo, "commit": commit, "license": "CC BY-SA 4.0", "ecu": d.get("ecu", []),
                   "signals": rows}, w, ensure_ascii=False, indent=1)
    with io.open(os.path.join(out, "obdb_source_notice.txt"), "w", encoding="utf-8") as w:
        w.write(NOTICE + "\nRepository: %s\nCommit: %s\nRaw file: %s\n" % (repo, commit or "(unknown)", d.get("notice", "")))
    by = collections.OrderedDict()
    for r in rows:
        by.setdefault((r["tx"], r["rx"]), []).append(r)
    with io.open(os.path.join(out, "obdb_%s.md" % MODEL), "w", encoding="utf-8") as w:
        w.write("# OBDb: %s signal set\n\n%s\n\nRepository: %s, commit %s. Value = (raw * mul / div) + add; "
                "raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.\n\n"
                % (MODEL, NOTICE, repo, commit or "(unknown)"))
        for (tx, rx), rs in by.items():
            w.write("## %s -> %s (%d signals)\n\n| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |\n"
                    "|---|---|---|---|---|---|---|---|---|---|---|\n" % (tx, rx, len(rs)))
            for r in rs:
                w.write("| %s | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s |\n" % (
                    r["request"], r["id"], r["name"], r["group"], r["unit"], r["bix"], r["bits"],
                    r["mul"], r["div"], r["add"], r["years"]))
        w.write("\n## ECUs of the source\n\n")
        for e in d.get("ecu", []):
            w.write("- %s: %s\n" % (e.get("hdr"), e.get("type")))
    print("signals", len(rows), "commands", len(d.get("commands", [])), "links", len(by))


main()
