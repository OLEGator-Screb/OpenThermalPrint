#!/usr/bin/env python3
"""Generate the built-in printer model catalog used by OpenThermalPrint.

Sources of truth:
- research/protocols/timiniprint-models.tsv (and original TiMini JSON in research/upstream)
- manual entries for models not present in TiMini (PeriPage, Marklife, Funny LX,
  Luck DP-L1S, extra Phomemo/Niimbot variants).
"""
from __future__ import annotations

import csv
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
UPSTREAM = ROOT / "research/upstream/TiMini-Print/timiniprint/data"
TSV = ROOT / "research/protocols/timiniprint-models.tsv"
OUT = ROOT / "core/model/src/main/kotlin/app/openthermalprint/core/model/BuiltinCatalogData.kt"

# Built-in models verified on real hardware.
TESTED_BUILTINS = {"toprint_hprt_esc_zl1"}

FAMILY = {
    "tiny": ("CAT_TINY", "default"),
    "tiny_prefixed": ("CAT_TINY", "prefixed"),
    "v5g": ("V5G", ""),
    "v5x": ("V5X", ""),
    "v5c": ("V5C", ""),
    "luck_normal": ("LUCK_NORMAL", ""),
    "luck_normal_a4": ("LUCK_A4", ""),
    "niimbot": ("NIIMBOT", ""),
    "funny_lx": ("FUNNY_LX", ""),
    "instaprint_core": ("INSTAPRINT", ""),
    "toprint_hprt_esc": ("TOPRINT_HPRT_ESC", ""),
    "toprint_tspl": ("TOPRINT_TSPL", ""),
    "eleph_tspl": ("ELEPH_TSPL", ""),
    "yk_astra_p1": ("YK_ASTRA", ""),
}

MANUFACTURER = {
    "CAT_TINY": "CAT_MEOW",
    "V5G": "V5",
    "V5X": "V5",
    "V5C": "V5",
    "NIIMBOT": "NIIMBOT",
    "PHOMEMO": "PHOMEMO",
    "PRINTMASTER": "PHOMEMO",
    "PHOMEMO_P12": "PHOMEMO",
    "PHOMEMO_D": "PHOMEMO",
    "PHOMEMO_M04": "PHOMEMO",
    "LUCK_NORMAL": "LUCK",
    "LUCK_A4": "LUCK",
    "PERIPAGE": "PERIPAGE",
    "MARKLIFE_L11": "MARKLIFE",
    "MARKLIFE_X2": "MARKLIFE",
    "MARKLIFE_P50": "MARKLIFE",
    "MARKLIFE_S8": "MARKLIFE",
    "TOPRINT_HPRT_ESC": "TOPRINT",
    "TOPRINT_TSPL": "TOPRINT",
    "ELEPH_ESC": "ELEPH",
    "ELEPH_TSPL": "ELEPH",
    "FUNNY_LX": "FUNNY_LX",
    "INSTAPRINT": "INSTAPRINT",
    "YK_ASTRA": "YK_ASTRA",
}


def kstr(value: str) -> str:
    return json.dumps(value, ensure_ascii=False)


def klist(values: list[str]) -> str:
    seen: list[str] = []
    for v in values:
        v = v.strip()
        if v and v not in seen:
            seen.append(v)
    if not seen:
        return "emptyList()"
    return "listOf(" + ", ".join(kstr(v) for v in seen) + ")"


def round8(value: int) -> int:
    return max(8, ((value + 7) // 8) * 8)


def normalize_alias(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9_+.\-]", "", value).strip("_-").upper()


def clean_aliases(raw: list[str]) -> list[str]:
    out: list[str] = []
    for a in raw:
        a = normalize_alias(a)
        if len(a) < 2:
            continue
        if a in {"PRINTER", "THERMAL", "P", "X1", "X2", "P1", "P2", "D1", "M1"}:
            continue
        if a not in out:
            out.append(a)
    # Prefer longer aliases first; keep enough short model codes for detection.
    out.sort(key=len, reverse=True)
    return out[:64]


def parse_detections(detections: str) -> list[str]:
    result: list[str] = []
    for part in detections.split("; "):
        if ":" not in part:
            continue
        kind, value = part.split(":", 1)
        if kind in {"exact_names", "prefixes", "substrings", "suffixes"}:
            for token in value.split("; "):
                token = token.strip()
                if kind == "substrings" and len(token) < 4:
                    continue
                result.append(token)
    return result


def ti_model_name(model_key: str) -> str:
    special = {
        "gb01": "Cat GB01",
        "gb02": "Cat GB02",
        "gb03": "Cat GB03",
        "gt01": "Cat GT01",
        "pocket_printer": "Pocket Printer (Tiny)",
        "phomemo_m02": "Phomemo M02",
        "phomemo_m02s": "Phomemo M02S",
        "phomemo_m02x": "Phomemo M02X",
        "phomemo_m02_pro": "Phomemo M02 Pro",
        "phomemo_t02": "Phomemo T02",
        "printmaster_m110": "PrintMaster M110",
        "printmaster_m120": "PrintMaster M120",
        "niimbot_d11": "Niimbot D11",
        "niimbot_d11s": "Niimbot D11S",
        "niimbot_d110": "Niimbot D110",
        "v5x": "V5X / MXW01",
        "mx05": "V5G MX05 / MX06",
        "mx10": "V5G MX10",
        "orgstra_s001": "Orgstra S001",
        "xeasylabel_hp6_c": "XEasyLabel HP6-C",
        "toprint_tspl_p1": "ToPrint P1 (TSPL)",
        "toprint_hprt_esc_zl1": "ToPrint P2 / P5 (HPRT ESC)",
        "toprint_hprt_esc_p11": "ToPrint P11 (HPRT ESC)",
        "toprint_hprt_esc_yhk": "ToPrint YHK (HPRT ESC)",
        "eleph_tspl_p1": "Eleph-label P1 (TSPL)",
        "funny_lx_d": "Funny LX D01–D08",
        "instaprint_ctp500_coreprint": "CorePrint CTP-500",
        "luck_d80": "Luck D80 / PeriPage A40",
        "luck_a40": "Luck A40",
        "luck_apa40": "Lujiang APA40/42/43",
        "luck_apa41": "Lujiang APA41",
        "luck_apa49": "Lujiang APA49 / E49",
        "luck_a49h": "Luck A49H",
        "luck_itp05": "ITP05 / TPA46 / DP-A4",
        "luck_itp06": "ITP06 / TPA46Pro",
        "luck_apa46y": "APA46Y",
        "luck_apl86": "APL86",
        "luck_apl86h": "APL86H",
        "luck_d80h": "D80H",
        "luck_u8": "Luck U8",
        "luck_a80h_way1": "DP-A80H",
        "luck_qirui_q1": "Qirui Q1",
        "luck_qirui_q2": "Qirui Q2",
        "luckp_a41": "LuckP A41",
        "luckp_a42": "LuckP A42",
        "luck_a2": "Luck PPA2",
        "luck_a2h": "Luck PPA2H",
        "luck_ppa2l": "Lujiang PPA2L",
        "luck_ppa2lh": "Lujiang PPA2LH",
    }
    if model_key in special:
        return special[model_key]
    if len(model_key) <= 8 and model_key.replace("_", "").isalnum():
        return model_key.upper()
    tokens = model_key.replace("_", " ").split()
    if not tokens:
        return model_key
    # Keep short model codes as-is; title-case descriptive words.
    return " ".join(t if len(t) <= 3 else t.capitalize() for t in tokens)


def build_timiniprint_entries() -> list[dict]:
    profiles = {p["profile_key"]: p for p in json.load(open(UPSTREAM / "printer_profiles.json"))}
    presets = json.load(open(UPSTREAM / "printer_paper_presets.json"))
    rows = list(csv.DictReader(open(TSV), delimiter="\t"))
    entries: list[dict] = []

    def preset_key(value):
        return value["key"] if isinstance(value, dict) else value

    for row in rows:
        key = row["model_key"]
        profile = profiles.get(row["profile_key"])
        if not profile:
            continue
        protocol = profile.get("protocol_default", {})
        raw_family = protocol.get("type", "")
        variant = protocol.get("packets_type", "") or ""
        if raw_family == "phomemo_esc":
            if variant.startswith("printmaster"):
                family = "PRINTMASTER"
                variant = "m110" if variant.endswith("m110") else "m120"
            else:
                family = "PHOMEMO"
                variant = variant or "m02"
        elif raw_family == "niimbot":
            family = "NIIMBOT"
            variant = variant or "d110"
        else:
            family, default_variant = FAMILY.get(raw_family, ("ESC_POS", ""))
            if not variant:
                variant = default_variant

        width = 384
        paper_mode = None
        rotation = False
        for preset_ref in profile.get("paper_presets", []):
            preset = presets.get(preset_key(preset_ref))
            if not preset:
                continue
            width = int(preset.get("paper_width_px") or preset.get("render_width_px") or 384)
            paper_mode = preset.get("paper_mode")
            rotation = int(preset.get("rotation_degrees") or 0) in (90, 270)
            break
        if family == "YK_ASTRA":
            width = 96
            rotation = True
        if family == "INSTAPRINT":
            width = 384
        width = round8(width)

        mode = (paper_mode or "").upper()
        if mode not in {"PLAIN", "TAG", "BLACK_TAG", "FOLDER", "TATTOO", "CIRCLE_TAG"}:
            if family == "NIIMBOT" or family in {"TOPRINT_HPRT_ESC", "TOPRINT_TSPL", "ELEPH_TSLP"}:
                mode = "TAG"
            elif family in {"ELEPH_TSPL", "ELEPH_ESC"}:
                mode = "TAG"
            elif family == "PRINTMASTER":
                mode = "TAG"
            else:
                mode = "PLAIN"

        aliases = [x for x in row["marketing_names"].split("; ") if x]
        aliases += parse_detections(row["detections"])
        aliases = clean_aliases(aliases)
        # Add a clean model key alias when it is meaningful.
        if len(key) >= 3:
            aliases = clean_aliases(aliases + [key.replace("_", " ")])

        cat_new = family == "CAT_TINY" and key in {"gb03", "gb03_2", "gb03ph", "gb03sl", "gb03_ph"}
        cat_feed = family == "CAT_TINY" and key in {"mx05", "mx06", "mx08", "mx09", "mx10"}

        defaults = profile.get("print_defaults", {}) if isinstance(profile.get("print_defaults"), dict) else {}
        density_block = (defaults.get("density") or {}).get("image") or {}
        speed_block = (defaults.get("speed") or {})
        density_min = density_block.get("low")
        density_default = density_block.get("middle")
        density_max = density_block.get("high")
        if not isinstance(density_min, int):
            density_min = 1
        if not isinstance(density_default, int):
            density_default = 8
        if not isinstance(density_max, int):
            density_max = 15
        if density_max <= density_min:
            density_max = density_min + 1
        density_default = max(density_min, min(density_max, density_default))
        speed_default = speed_block.get("image") if isinstance(speed_block, dict) else None
        if not isinstance(speed_default, int) or speed_default <= 0:
            speed_default = 32
        if family == "PHOMEMO":
            density_min, density_max, density_default = 1, 4, max(1, min(4, density_default))
        elif family == "PRINTMASTER":
            density_min, density_max = 1, 15
            density_default = max(1, min(15, density_default if density_default else 10))
        elif family == "NIIMBOT":
            density_min, density_max = 1, 5
            density_default = max(1, min(5, density_default))
        elif family == "YK_ASTRA":
            density_min, density_max, density_default = 1, 15, 9
            speed_default = 25
        elif family == "INSTAPRINT":
            density_min, density_max, density_default = 0, 255, 15
        elif family in {"MARKLIFE_L11", "MARKLIFE_X2", "MARKLIFE_P50", "MARKLIFE_S8"}:
            density_min, density_max = 1, 3
            density_default = 2
        entries.append(
            {
                "driverId": f"builtin.{key}",
                "modelKey": key,
                "displayName": ti_model_name(key),
                "family": family,
                "variant": variant,
                "widthDots": width,
                "dpi": int(profile.get("dev_dpi") or row.get("dpi") or 203),
                "aliases": aliases,
                "defaultPaperMode": mode,
                "rotate": rotation,
                "flipVertical": False,
                "catNewKind": cat_new,
                "catProblemFeeding": cat_feed,
                "pageHeightDots": 0,
                "preferredTransport": "SPP" if family in {"PERIPAGE", "MARKLIFE_S8"} else "BLE",
                "densityMin": density_min,
                "densityMax": density_max,
                "defaultDensity": density_default,
                "defaultSpeed": speed_default,
                "tested": key in TESTED_BUILTINS,
            }
        )
    return entries


def manual(
    model_key: str,
    display_name: str,
    family: str,
    variant: str = "",
    width: int = 384,
    dpi: int = 203,
    aliases: list[str] | None = None,
    paper: str = "PLAIN",
    rotate: bool = False,
    transport: str = "BLE",
    density_min: int | None = None,
    density_max: int | None = None,
    default_density: int | None = None,
    default_speed: int = 32,
    tested: bool = False,
) -> dict:
    if family.startswith("MARKLIFE_"):
        density_min = 1 if density_min is None else density_min
        density_max = 3 if density_max is None else density_max
        default_density = 2 if default_density is None else default_density
    elif family in {"PHOMEMO", "PHOMEMO_P12", "PHOMEMO_D"}:
        density_min = 1 if density_min is None else density_min
        density_max = 4 if density_max is None else density_max
        default_density = 2 if default_density is None else default_density
    density_min = 1 if density_min is None else density_min
    density_max = 15 if density_max is None else density_max
    default_density = 8 if default_density is None else default_density
    return {
        "driverId": f"builtin.{model_key}",
        "modelKey": model_key,
        "displayName": display_name,
        "family": family,
        "variant": variant,
        "widthDots": round8(width),
        "dpi": dpi,
        "aliases": clean_aliases(aliases or []),
        "defaultPaperMode": paper,
        "rotate": rotate,
        "flipVertical": False,
        "catNewKind": False,
        "catProblemFeeding": False,
        "pageHeightDots": 0,
        "preferredTransport": transport,
        "densityMin": density_min,
        "densityMax": density_max,
        "defaultDensity": default_density,
        "defaultSpeed": default_speed,
        "tested": tested,
    }


def manual_entries() -> list[dict]:
    out: list[dict] = []

    # PeriPage (SPP, legacy A6/A6+/A40/A40+).
    out += [
        manual("peripage_a6", "PeriPage A6", "PERIPAGE", "a6", 384, aliases=["PeriPage A6", "A6", "F622"], transport="SPP"),
        manual("peripage_a6p", "PeriPage A6+", "PERIPAGE", "a6p", 576, aliases=["PeriPage A6+", "PeriPage+", "A6+"], transport="SPP"),
        manual("peripage_a40", "PeriPage A40", "PERIPAGE", "a40", 1728, aliases=["PeriPage A40", "PeriPage_A40"], transport="SPP"),
        manual("peripage_a40p", "PeriPage A40+", "PERIPAGE", "a40p", 1848, aliases=["PeriPage A40+", "A40+"], transport="SPP"),
    ]

    # LuckPrinter DP-L1S / Crafts & Co 3128 / Luck Jingle pocket printers.
    out += [
        manual("dp_l1s", "C&Co 3128 / DP-L1S", "LUCK_NORMAL", "dp_l1s", 384,
               aliases=["DP-L1S", "DP_L1S", "C&Co 3128", "CCO 3128", "Crafts & Co", "L1S"], paper="PLAIN",
               transport="BLE", density_max=2, default_density=1),
    ]

    # Marklife L11 family (BLE).
    for key, name, width in [
        ("marklife_p15", "Marklife P15", 384),
        ("marklife_p15r", "Marklife P15R", 384),
        ("marklife_p15s", "Marklife P15S", 384),
        ("marklife_p12", "Marklife P12", 384),
        ("marklife_p11", "Marklife P11", 384),
        ("marklife_p7", "Marklife P7 / P7R", 384),
        ("marklife_lp90", "Marklife LP90", 384),
        ("marklife_lp15", "Marklife LP15", 384),
        ("marklife_m1", "Marklife M1", 384),
        ("marklife_s15", "Marklife S15", 384),
        ("marklife_s12", "Marklife S12", 384),
        ("marklife_p1s", "Marklife P1s", 384),
        ("marklife_lpc74", "Marklife LPC74", 384),
    ]:
        out.append(manual(key, name, "MARKLIFE_L11", key.replace("marklife_", "l11_"), width,
                          aliases=[name.replace("Marklife ", ""), key.replace("marklife_", "").upper()]))

    # Marklife X2 / P50 / SPP.
    out += [
        manual("marklife_m60", "Marklife M60", "MARKLIFE_X2", "x2", 384, aliases=["M60", "X2"]),
        manual("marklife_x2", "Marklife X2", "MARKLIFE_X2", "x2", 384, aliases=["X2"]),
        manual("marklife_p50", "Marklife P50", "MARKLIFE_P50", "p50", 384, aliases=["P50"]),
        manual("marklife_p50s", "Marklife P50S", "MARKLIFE_P50", "p50", 384, aliases=["P50S"]),
        manual("marklife_d50", "Marklife D50", "MARKLIFE_P50", "p50", 384, aliases=["D50"]),
        manual("marklife_p80", "Marklife P80", "MARKLIFE_P50", "p80", 384, aliases=["P80"]),
        manual("marklife_t3", "Marklife T3", "MARKLIFE_P50", "p80", 384, aliases=["T3"]),
        manual("marklife_s2", "Marklife S2", "MARKLIFE_X2", "s2", 384, aliases=["S2"]),
        manual("marklife_s8", "Marklife S8", "MARKLIFE_S8", "s8", 384, aliases=["S8"], transport="SPP", density_max=3, default_density=2),
        manual("marklife_d210", "Marklife D210", "MARKLIFE_S8", "d210", 384, aliases=["D210"], transport="SPP", density_max=15, default_density=13),
    ]

    # Phomemo models not present in the TiMini catalog.
    out += [
        manual("phomemo_p12", "Phomemo P12 / P12 Pro", "PHOMEMO_P12", "p12", 96, aliases=["P12", "P12PRO", "P12 PRO"], rotate=True),
        manual("phomemo_a30", "Phomemo A30", "PHOMEMO_P12", "p12", 120, aliases=["A30"], rotate=True),
        manual("phomemo_d30", "Phomemo D30 / D35 / D50", "PHOMEMO_D", "d30", 120, aliases=["D30", "D35", "D50"], paper="TAG", rotate=True),
        manual("phomemo_q30", "Phomemo Q30 / Q30S", "PHOMEMO_D", "d30", 120, aliases=["Q30", "Q30S"], paper="TAG", rotate=True),
        manual("phomemo_m03", "Phomemo M03", "PHOMEMO", "m03", 432, aliases=["M03"]),
        manual("phomemo_m200", "Phomemo M200 / M250", "PHOMEMO", "m200", 608, aliases=["M200", "M250"]),
        manual("phomemo_m04s", "Phomemo M04S / M04AS", "PHOMEMO_M04", "m04", 1232, dpi=300, aliases=["M04", "M04S", "M04AS"]),
        manual("phomemo_pm241", "Phomemo PM-241-BT", "TOPRINT_TSPL", "tspl", 816, aliases=["PM-241", "PM241", "PM241BT"], paper="TAG"),
    ]

    # Niimbot models not present in TiMini.
    out += [
        manual("niimbot_d101", "Niimbot D101", "NIIMBOT", "d110", 200, aliases=["D101"], paper="TAG", density_max=3, default_density=2),
        manual("niimbot_b18", "Niimbot B18", "NIIMBOT", "v4", 112, aliases=["B18"], paper="TAG", density_max=3, default_density=2),
        manual("niimbot_b3s", "Niimbot B3S / B24", "NIIMBOT", "v4", 576, aliases=["B3S", "B24"], paper="TAG", density_max=5, default_density=3),
        manual("niimbot_b21_pro", "Niimbot B21 Pro", "NIIMBOT", "d110mv4", 384, aliases=["B21_PRO", "B21 PRO"], paper="TAG"),
        manual("niimbot_b1_pro", "Niimbot B1 Pro", "NIIMBOT", "d110mv4", 384, aliases=["B1_PRO", "B1 PRO"], paper="TAG"),
        manual("niimbot_h1s", "Niimbot H1S", "NIIMBOT", "h1s", 384, aliases=["H1S"], paper="TAG", density_max=3, default_density=2),
        manual("niimbot_d110m", "Niimbot D110M", "NIIMBOT", "d110", 96, aliases=["D110_M", "D110M"], paper="TAG"),
    ]

    # Funny LX.
    for i in range(1, 9):
        code = f"LX-D{i:02d}"
        out.append(manual(f"funny_lx_d{i:02d}", f"Funny LX {code}", "FUNNY_LX", "lx_d_direct", 384,
                          aliases=[code, f"LX-D0{i}".replace("08", "8")], density_max=7, default_density=4))

    return out


def render(entries: list[dict]) -> str:
    lines = [
        "package app.openthermalprint.core.model",
        "",
        "// GENERATED by tools/gen_builtin_catalog.py — edit the generator instead of this file.",
        "val BUILTIN_DRIVER_SPECS: List<BuiltinDriverSpec> = listOf(",
    ]
    for e in entries:
        lines.append("    BuiltinDriverSpec(")
        lines.append(f"        driverId = {kstr(e['driverId'])},")
        lines.append(f"        modelKey = {kstr(e['modelKey'])},")
        lines.append(f"        displayName = {kstr(e['displayName'])},")
        lines.append(f"        manufacturer = PrinterManufacturer.{MANUFACTURER.get(e['family'], 'GENERIC')},")
        lines.append(f"        family = PrinterProtocolFamily.{e['family']},")
        lines.append(f"        variant = {kstr(e['variant'])},")
        lines.append(f"        widthDots = {e['widthDots']},")
        lines.append(f"        dpi = {e['dpi']},")
        if e["aliases"]:
            lines.append(f"        aliases = {klist(e['aliases'])},")
        lines.append(f"        defaultPaperMode = BuiltinPaperMode.{e['defaultPaperMode']},")
        if e["rotate"]:
            lines.append("        rotate = true,")
        if e["flipVertical"]:
            lines.append("        flipVertical = true,")
        if e["catNewKind"]:
            lines.append("        catNewKind = true,")
        if e["catProblemFeeding"]:
            lines.append("        catProblemFeeding = true,")
        if e["preferredTransport"] != "BLE":
            lines.append(f"        preferredTransport = TransportType.{e['preferredTransport']},")
        if e["densityMin"] != 1:
            lines.append(f"        densityMin = {e['densityMin']},")
        if e["densityMax"] != 15:
            lines.append(f"        densityMax = {e['densityMax']},")
        if e["defaultDensity"] != 8:
            lines.append(f"        defaultDensity = {e['defaultDensity']},")
        if e["defaultSpeed"] != 32:
            lines.append(f"        defaultSpeed = {e['defaultSpeed']},")
        if e["tested"]:
            lines.append("        tested = true,")
        lines.append("    ),")
    lines.append(")")
    lines.append("")
    return "\n".join(lines)


def main() -> None:
    entries = build_timiniprint_entries() + manual_entries()
    # Stable order: manufacturer order in the enum, then display name.
    entries.sort(key=lambda e: (MANUFACTURER.get(e["family"], "GENERIC"), e["displayName"].lower(), e["driverId"]))
    OUT.write_text(render(entries))
    print(f"Wrote {len(entries)} built-in models to {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
