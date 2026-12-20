#!/usr/bin/env python3
"""Build app/src/main/assets/sets.json from Rebrickable's CSV dumps.

Download these files from https://rebrickable.com/downloads/ into one folder
(keep them gzipped, or unzip them, both work):
    inventories.csv.gz, inventory_parts.csv.gz, parts.csv.gz, colors.csv.gz
Optional (adds set names, year and box image): sets.csv.gz

Usage:
    python tools/build_sets_json.py <csv_folder> [--sets sets.txt] [--out app/src/main/assets/sets.json]
"""
import argparse
import csv
import gzip
import io
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def open_csv(folder: Path, name: str):
    for candidate in (folder / f"{name}.csv.gz", folder / f"{name}.csv"):
        if candidate.exists():
            if candidate.suffix == ".gz":
                return csv.DictReader(io.TextIOWrapper(gzip.open(candidate), encoding="utf-8"))
            return csv.DictReader(open(candidate, encoding="utf-8", newline=""))
    return None


def require(folder: Path, name: str):
    reader = open_csv(folder, name)
    if reader is None:
        raise SystemExit(f"Missing {name}.csv(.gz) in {folder}")
    return reader


def read_set_list(path: Path) -> list[str]:
    nums = []
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            nums.append(line if "-" in line else f"{line}-1")
    return nums


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("csv_folder", type=Path)
    ap.add_argument("--sets", type=Path, default=ROOT / "tools" / "sets.txt")
    ap.add_argument("--out", type=Path, default=ROOT / "app" / "src" / "main" / "assets" / "sets.json")
    args = ap.parse_args()

    wanted = read_set_list(args.sets)
    wanted_set = set(wanted)

    # Latest inventory version per set.
    inv_for_set: dict[str, tuple[int, str]] = {}
    for row in require(args.csv_folder, "inventories"):
        s = row["set_num"]
        if s in wanted_set:
            v = int(row["version"])
            if s not in inv_for_set or v > inv_for_set[s][0]:
                inv_for_set[s] = (v, row["id"])
    inv_ids = {inv_id: s for s, (_, inv_id) in inv_for_set.items()}

    colors = {r["id"]: r for r in require(args.csv_folder, "colors")}

    lines: dict[str, list[dict]] = {s: [] for s in wanted}
    part_nums = set()
    for row in require(args.csv_folder, "inventory_parts"):
        s = inv_ids.get(row["inventory_id"])
        if s is None:
            continue
        part_nums.add(row["part_num"])
        c = colors.get(row["color_id"], {})
        lines[s].append({
            "partNum": row["part_num"],
            "colorId": int(row["color_id"]),
            "colorName": c.get("name", "?"),
            "colorRgb": c.get("rgb", "888888"),
            "quantity": int(row["quantity"]),
            "isSpare": row["is_spare"].strip().lower() in ("t", "true", "1"),
            "imageUrl": row.get("img_url") or None,
        })

    part_names = {}
    for row in require(args.csv_folder, "parts"):
        if row["part_num"] in part_nums:
            part_names[row["part_num"]] = row["name"]

    meta = {}
    sets_reader = open_csv(args.csv_folder, "sets")
    if sets_reader is not None:
        for row in sets_reader:
            if row["set_num"] in wanted_set:
                meta[row["set_num"]] = row

    out_sets = []
    missing = []
    for s in wanted:
        if s not in inv_for_set:
            missing.append(s)
            continue
        parts = lines[s]
        for p in parts:
            p["name"] = part_names.get(p["partNum"], p["partNum"])
        # Bigger groups first is nicer to search: sort by colour, then part name.
        parts.sort(key=lambda p: (p["isSpare"], p["colorName"], p["name"]))
        m = meta.get(s, {})
        num = s.split("-")[0]
        out_sets.append({
            "setNum": s,
            "name": m.get("name", s),
            "year": int(m["year"]) if m.get("year") else None,
            "numParts": int(m["num_parts"]) if m.get("num_parts") else sum(p["quantity"] for p in parts if not p["isSpare"]),
            "imageUrl": m.get("img_url") or None,
            "instructionsUrl": f"https://www.lego.com/pt-pt/service/building-instructions/{num}",
            "parts": parts,
        })

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps({"sets": out_sets}, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"Wrote {len(out_sets)} sets to {args.out}")
    if missing:
        print("Not found in Rebrickable:", ", ".join(missing))


if __name__ == "__main__":
    main()
