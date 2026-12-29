"""Reuse unchanged libretro dependencies from an immutable, verified official IPA.

The application, Info.plist, Swift runtime, and application resources are never restored.
This verifies dependency provenance/structure; it does not certify gameplay.
"""
import argparse
import hashlib
import json
import plistlib
import stat
import struct
import subprocess
import urllib.request
import zipfile
from pathlib import Path, PurePosixPath

from validate_ipa import validate_ipa

BASE = "7741a542dd5e8d0f6e38e0fe8d422353b12ea01a"
SOURCE = "https://github.com/GBrum0o0/BRUMCLASSICS/releases/download/ios-v0.46.0/BRUMCLASSICS-MOVEL-IOS-0.46.0.ipa"
SHA256 = "54540b7af9414a74955df070fd05081a9a7957354132f5fb518cb537e29cc6b7"
SOURCE_BYTES = 69338201
CORES = tuple(name + "_libretro_ios.dylib" for name in (
    "mgba", "skyemu", "geolith", "gearsystem", "nestopia", "mednafen_pce_fast",
    "bsnes_mercury_performance", "mednafen_wswan", "ppsspp", "mupen64plus_next",
    "mednafen_psx", "mednafen_saturn", "stella2014", "blastem", "flycast", "dolphin",
    "azahar", "mamearcade2016",
))
INPUTS = (
    "ios/build-heavy-experimental.sh", "ios/build-arcade-experimental.sh", "ios/build-ios.sh",
    "ios/prepare_ppsspp_assets.py", "ios/patches", "ios/licenses",
    "LICENSES/GPL-3.0.txt", "LICENSES/rcheevos-LICENSE.txt",
    "LICENSES/PokeAPI-LICENSE.txt", "LICENSES/POKEDEX-NOTICES.txt",
    "shared/brum-core/libretro_shim", "ios/package_ipa.py", "ios/validate_ipa.py",
    "ios/BRUMCLASSICSMobile/BRUMCLASSICSMobile-Bridging-Header.h",
)
CONDITION = "        if: ${{ !inputs.reuse_published_cores }}\n"


def digest(data):
    return hashlib.sha256(data).hexdigest()


def core_recipe(text):
    text = text.replace("\r\n", "\n")
    begin = text.index("      - name: Compilar núcleo integrado mGBA\n")
    end = text.index("      - name: Marcar pacote de diagnóstico iOS\n", begin)
    return text[begin:end].replace(CONDITION, "")


def verify_inputs(repo):
    git = lambda *args: subprocess.run(["git", *args], cwd=repo, check=True, capture_output=True)
    try:
        git("cat-file", "-e", BASE + "^{commit}")
    except subprocess.CalledProcessError:
        git("fetch", "--no-tags", "--depth=1", "origin", BASE)
    git("diff", "--exit-code", BASE, "--", *INPUTS)
    original = git("show", BASE + ":.github/workflows/build-ios-personal.yml").stdout.decode("utf-8")
    current = (repo / ".github/workflows/build-ios-personal.yml").read_text(encoding="utf-8")
    if core_recipe(original) != core_recipe(current):
        raise ValueError("Core pins or build recipes changed; compile dependencies instead")
    return digest(core_recipe(original).encode())


def verify_exports(binary):
    if len(binary) < 32:
        raise ValueError("Truncated core")
    magic, cpu, _, kind, commands = struct.unpack_from("<IIIII", binary)
    if (magic, cpu, kind) != (0xFEEDFACF, 0x0100000C, 6):
        raise ValueError("Expected arm64 Mach-O dynamic library")
    offset, symbols = 32, None
    for _ in range(commands):
        command, size = struct.unpack_from("<II", binary, offset)
        if size < 8 or offset + size > len(binary):
            raise ValueError("Invalid Mach-O command")
        if command == 2:
            symbols = struct.unpack_from("<IIII", binary, offset + 8)
        offset += size
    if symbols is None:
        raise ValueError("Core exports are absent")
    symoff, count, stroff, strsize = symbols
    if symoff + count * 16 > len(binary) or stroff + strsize > len(binary):
        raise ValueError("Invalid Mach-O symbol table")
    names = set()
    strings = binary[stroff:stroff + strsize]
    for index in range(count):
        name, flags = struct.unpack_from("<IB", binary, symoff + index * 16)
        if flags & 1 and flags & 0x0E and name < len(strings):
            end = strings.find(b"\0", name)
            if end >= 0 and (strings.startswith(b"_retro_", name) or strings.startswith(b"_brum_", name)):
                names.add(strings[name:end])
    required = ("retro_init", "retro_deinit", "retro_run", "retro_load_game", "retro_unload_game",
                "retro_set_environment", "retro_set_video_refresh", "retro_set_input_state")
    if any(("_" + name).encode() not in names for name in required):
        raise ValueError("Required libretro exports missing")
    return names


def restore(archive_path, app=None, recipe_hash=None):
    if digest(Path(archive_path).read_bytes()) != SHA256:
        raise ValueError("Official dependency IPA SHA256 mismatch")
    validation = validate_ipa(archive_path, "0.46.0")
    if validation["build"] != "79" or len(validation["integratedCores"]) != len(CORES):
        raise ValueError("Unexpected dependency package identity")
    preserved = {}
    if app is not None:
        app = Path(app).resolve()
        info = plistlib.loads((app / "Info.plist").read_bytes())
        if (info.get("CFBundleIdentifier"), info.get("CFBundleShortVersionString"), info.get("CFBundleVersion")) != (
                "com.brumclassics.mobile.ios", "0.49.3", "87"):
            raise ValueError("Compile the new 0.49.3/build87 application before restoring dependencies")
        for name in ("Info.plist", info["CFBundleExecutable"]):
            preserved[name] = digest((app / name).read_bytes())
    records = []
    with zipfile.ZipFile(archive_path) as archive:
        prefix = "Payload/BRUMCLASSICSMobile.app/"
        expected = {"Frameworks/" + name for name in CORES}
        selected = []
        for entry in archive.infolist():
            if not entry.filename.startswith(prefix) or entry.is_dir():
                continue
            name = entry.filename[len(prefix):]
            path = PurePosixPath(name)
            notice = len(path.parts) == 2 and path.parts[0] == "Frameworks" and path.suffix in (".txt", ".md")
            if name not in expected and not name.startswith("Frameworks/CoreAssets/") and not notice:
                continue
            mode = entry.external_attr >> 16
            if path.is_absolute() or ".." in path.parts or "\\" in name or stat.S_ISLNK(mode):
                raise ValueError("Unsafe dependency path")
            data = archive.read(entry)
            if name in expected:
                exports = verify_exports(data)
                if path.name == "ppsspp_libretro_ios.dylib" and b"_brum_retro_stop_step" not in exports:
                    raise ValueError("PPSSPP cooperative stop export missing")
            selected.append((name, data, mode))
        if {name for name, _, _ in selected if name in expected} != expected:
            raise ValueError("Not all 18 explicit dependencies are present")
        for name, data, mode in selected:
            records.append({"path": name, "bytes": len(data), "sha256": digest(data)})
            if app is not None:
                target = app / name
                target.resolve().relative_to(app)
                if target.exists() and target.read_bytes() != data:
                    raise ValueError("A different dependency already exists; refusing to overwrite")
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
                target.chmod(mode & 0o777 or 0o644)
                if name in expected:
                    target.chmod(0o755)
        for name, before in preserved.items():
            if digest((app / name).read_bytes()) != before:
                raise ValueError("New application identity/executable must remain unchanged")
    return {"method": "unchanged-official-dependencies", "sourceRelease": "ios-v0.46.0",
            "sourceURL": SOURCE, "sourceSHA256": SHA256, "sourceCommit": BASE,
            "recipeSHA256": recipe_hash, "coreCount": len(CORES), "applicationFilesPreserved": app is not None,
            "gameplayValidated": False, "files": records}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--app", type=Path)
    parser.add_argument("--archive", type=Path)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    repo = Path(__file__).resolve().parent.parent
    recipe_hash = verify_inputs(repo)
    archive = args.archive or args.report.parent / "official-core-dependencies-0.46.0.ipa"
    archive.parent.mkdir(parents=True, exist_ok=True)
    if not archive.exists():
        with urllib.request.urlopen(urllib.request.Request(SOURCE, headers={"User-Agent": "BRUMCLASSICS-Build"}), timeout=120) as response, archive.open("xb") as output:
            total = 0
            while chunk := response.read(1024 * 1024):
                total += len(chunk)
                if total > SOURCE_BYTES:
                    raise ValueError("Official dependency download exceeds its verified size")
                output.write(chunk)
    result = restore(archive, args.app, recipe_hash)
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print("VERIFIED_OFFICIAL_CORE_DEPENDENCIES", result["coreCount"], "files", len(result["files"]))


if __name__ == "__main__":
    main()
