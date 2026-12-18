#!/usr/bin/env python3
"""Import measured controller surfaces into a standalone InfiniPlay checkout."""

import argparse
import hashlib
import json
from pathlib import Path
from xml.etree import ElementTree

# Source component IDs map to the existing InfiniPlay control IDs. Region and
# media variants that used the same pad share its artwork and measurements.
PADS = {
    "vectrex": ("GCE - Milton Bradley/Vectrex", "VECTREX",
                "stick-cap=stick button-1=1 button-2=2 button-3=3 button-4=4"),
    "jaguar": ("Atari/Jaguar", "JAGUAR", "button-a=A button-b=B button-c=C pause=PAUSE option=OPTION"),
    "3do": ("3DO Company and licensed makers/3DO Interactive Multiplayer", "THREEDO",
            "button-a=A button-b=B button-c=C button-p=P button-x=X"),
    "saturn": ("Sega/Saturn", "SATURN", "button-a=A button-b=B button-c=C button-x=X button-y=Y button-z=Z start=START"),
    "atari2600": ("Atari/2600", "ATARI2600", "joystick-handle=dpad fire=FIRE"),
    "atari5200": ("Atari/5200", "ATARI5200", "stick-cap=stick start=START pause=PAUSE reset=RESET"),
    "atari7800": ("Atari/7800", "ATARI7800", "button-b=1 button-a=2"),
    "lynx": ("Atari/Lynx", "LYNX", "button-a-lower=A button-b-lower=B option-1=OPTION_1 option-2=OPTION_2 pause=PAUSE"),
    "sg1000": ("Sega/SG-1000", "SG1000 SC3000", "button-one=1 button-two=2"),
    "mastersystem": ("Sega/Mark III - Master System", "MASTERSYSTEM", "button-one=1 button-two=2"),
    "gamegear": ("Sega/Game Gear", "GAMEGEAR", "button-one=1 button-two=2 start=START"),
    "nes": ("Nintendo/Famicom - NES", "NES FDS", "button-a=A button-b=B start select"),
    "snes": ("Nintendo/Super Famicom - SNES", "SNES", "button-a=A button-b=B button-x=X button-y=Y start select"),
    "gb": ("Nintendo/Game Boy family", "GB", "button-a=A button-b=B start select"),
    "gba": ("Nintendo/Game Boy Advance family", "GBA", "button-a=A button-b=B start select"),
    "pce": ("Hudson Soft - NEC/PC Engine - TurboGrafx-16", "PCE PCECD",
            "button-i=I button-ii=II select=SELECT run=RUN"),
    "genesis": ("Sega/Genesis - Mega Drive:3-button", "MEGADRIVE SEGACD",
                "button-a=A button-b=B button-c=C start=start"),
    "genesis6": ("Sega/Genesis - Mega Drive:6-button", "SEGA32X",
                 "button-a=A button-b=B button-c=C button-x=X button-y=Y button-z=Z start=START"),
    "neogeo": ("SNK/Neo Geo AES", "NEOGEO",
               "joystick-ball=dpad button-a=A button-b=B button-c=C button-d=D start=START select=SELECT"),
    "ngp": ("SNK/Neo Geo Pocket", "NGP", "thumbstick=dpad button-a=A button-b=B option=OPTION"),
    "ngpc": ("SNK/Neo Geo Pocket Color", "NGPC", "thumbstick=dpad button-a=A button-b=B option=OPTION"),
    "wonderswan": ("Bandai/WonderSwan", "WONDERSWAN", "a=A b=B start=START"),
    "wonderswancolor": ("Bandai/WonderSwan Color", "WONDERSWANCOLOR", "a=A b=B start=START"),
    "n64": ("Nintendo/Nintendo 64", "N64",
            "analog-stick=stick button-a=A button-b=B start c-up=C↑ c-down=C↓ c-left=C← c-right=C→"),
    "psx": ("Sony/PlayStation", "PSX", "square=□ triangle=△ circle=○ cross=× start select"),
    "psp": ("Sony/PlayStation Portable - PSP", "PSP", "analog-nub=stick square=□ triangle=△ circle=○ cross=× start select"),
    "ds": ("Nintendo/Nintendo DS family", "DS", "button-a=A button-b=B button-x=X button-y=Y start select"),
    "3ds": ("Nintendo/Nintendo 3DS family", "THREEDS",
            "circle-pad=stick button-a=A button-b=B button-x=X button-y=Y start select"),
    "dreamcast": ("Sega/Dreamcast", "DREAMCAST", "analog-stick=stick dpad button-a=A button-b=B button-x=X button-y=Y start"),
    "gamecube": ("Nintendo/GameCube", "GAMECUBE", "left-stick=stick c-stick=right-stick dpad button-a=A button-b=B button-x=X button-y=Y start"),
    "xbox": ("Microsoft/Xbox", "XBOX", "left-stick=stick right-stick dpad button-a=A button-b=B button-x=X button-y=Y button-white=white button-black=black back=select start"),
    "ps2": ("Sony/PlayStation 2", "PS2", "left-stick=stick right-stick dpad cross=× circle=○ square=□ triangle=△ start select"),
    "sc3000-keyboard": ("Sega/SC-3000", "", ""),
}


def control_ids(profile, components, pairs):
    if profile == "sc3000-keyboard":
        return {key: key for key in components if key not in {"key-pi", "key-reset"}}
    mappings = {}
    for pair in pairs.split():
        source, _, dest = pair.partition("=")
        mappings[source] = dest.replace("_", " ") if dest else source
    if "dpad" in components:
        mappings["dpad"] = "dpad"
    if profile in {"jaguar", "atari5200"}:
        for key in "123456789*0#":
            source = "key-" + {"*": "star", "#": "pound"}.get(key, key)
            if source in components:
                mappings[source] = ("key_" if profile == "atari5200" else "") + key
    if profile.startswith("wonderswan"):
        mappings.update({key: key.upper() for key in ("x1", "x2", "x3", "x4", "y1", "y2", "y3", "y4")})
    return mappings


def import_pack(source, out):
    profiles = {}
    consoles = {}
    for profile, (source_name, names, pairs) in PADS.items():
        console, _, variant = source_name.partition(":")
        model = source / console
        directory = model / "controls"
        if variant:
            directory /= Path("variants") / variant
        layout = directory / "layout.json"
        descriptor = json.loads(layout.read_bytes())
        components = {item["id"]: item for item in descriptor["components"]}
        controls = {}
        for component_id, control_id in control_ids(profile, components, pairs).items():
            component = components[component_id]
            asset = (directory / component["asset"]).read_bytes()
            if b"<!DOCTYPE" in asset or b"<!ENTITY" in asset:
                raise ValueError(f"Unexpected declaration in {layout}: {component_id}")
            svg = ElementTree.fromstring(asset)
            if svg.tag != "{http://www.w3.org/2000/svg}svg":
                raise ValueError(f"Invalid SVG in {layout}: {component_id}")
            asset_path = f"{profile}/{component_id}.svg"
            target = out / asset_path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(asset)
            controls[control_id] = {
                "svg": asset_path,
                **{name: component[name] for name in ("x", "y", "width", "height", "rotation", "zIndex")},
            }
        profiles[profile] = {
            "model": descriptor["controller"],
            "source": source_name,
            "sourceLayoutSha256": hashlib.sha256(layout.read_bytes()).hexdigest(),
            "referenceCredit": (model / "reference/SOURCES.md").read_text().split("\n\n")[1],
            "controls": controls,
        }
        for name in names.split():
            consoles[name] = profile

    # The Genesis and Sega CD Start buttons share the same SVG and coordinates.
    profiles["genesis"]["controls"]["START"] = profiles["genesis"]["controls"]["start"]
    vmu=Path(__file__).resolve().parents[1]/"artwork/controller-references/vmu/assets.json"
    if vmu.exists():
        profiles["vmu"]=json.loads(vmu.read_text())["profile"]
        consoles["VMU"]="vmu"
    data = {"consoles": consoles, "profiles": profiles}
    (out / "layouts.json").write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("catalog", type=Path, help="controller project's supported-consoles directory")
    args = parser.parse_args()
    import_pack(args.catalog, Path(__file__).resolve().parents[1] / "src/main/assets/controllers")
