#!/usr/bin/env python3
"""把已验证的游戏包和独立插件嵌套为一个可自动选本机架构的 game-all.jar。"""

from __future__ import annotations

import argparse
import io
import tempfile
import zipfile
from pathlib import Path

EXPECTED_IDS = {
    "rustedwarfare.librocket",
    "rustedwarfare.original-rmlui",
    "rustedwarfare.material-ui",
    "rustedwarfare.hig-ui",
    "rustedwarfare.fluent-ui",
}
DECLARATION_PREFIX = "META-INF/rw-plugins/"
BUNDLED_PREFIX = "META-INF/rw-bundled-plugins/"
RMLUI_NATIVES = {
    "META-INF/natives/win-x86/rw_rmlui.dll",
    "META-INF/natives/win-x64/rw_rmlui.dll",
    "META-INF/natives/linux-x64/librw_rmlui.so",
    "META-INF/natives/linux-arm/librw_rmlui.so",
    "META-INF/natives/linux-arm64/librw_rmlui.so",
    "META-INF/natives/macos-x64/librw_rmlui.dylib",
    "META-INF/natives/macos-arm64/librw_rmlui.dylib",
}
LIBROCKET_NATIVES = {
    f"META-INF/natives/librocket/{platform}/{library}"
    for platform, libraries in {
        "windows-x86": ("libgcc_s_dw2-1.dll", "zlib1.dll", "freetype6.dll", "libstdc++-6.dll",
                        "libRocketCore.dll", "libRocketControls.dll", "libRocketDebugger.dll", "rocketConnector.dll"),
        "windows-x86_64": ("freetype.dll", "librocket64.dll", "rocketConnector64.dll"),
        "linux-x86_64": ("libfreetype.so.6", "libRocketCore.so.1", "libRocketControls.so.1", "libRocketDebugger.so.1", "librocketConnector.so"),
    }.items()
    for library in libraries
}


def archive_entries(source: Path | bytes) -> dict[str, bytes]:
    """读取归档并拒绝重名条目，避免校验内容与 JVM 实际读取不一致。"""
    stream = io.BytesIO(source) if isinstance(source, bytes) else source
    with zipfile.ZipFile(stream) as archive:
        items = [item for item in archive.infolist() if not item.is_dir()]
        if len(items) != len({item.filename for item in items}):
            raise ValueError("Duplicate archive entry")
        return {item.filename: archive.read(item) for item in items}


def declaration_id(source: Path | bytes, label: str = "archive") -> str:
    """读取唯一插件身份；缺失或重复声明都使组包失败。"""
    values = []
    for name, data in archive_entries(source).items():
        if name.startswith(DECLARATION_PREFIX) and name.endswith(".properties"):
            for line in data.decode("utf-8").splitlines():
                if line.startswith("id="):
                    values.append(line[3:].strip())
    if len(values) != 1:
        raise ValueError(f"{label} must contain exactly one plugin declaration")
    return values[0]


def merge_rmlui(paths: list[Path], output: Path) -> Path:
    """合并同一构建的各架构 JNI；非 native 内容必须逐字一致。"""
    if len(paths) != len(RMLUI_NATIVES):
        raise ValueError(f"Expected {len(RMLUI_NATIVES)} RmlUi desktop architecture JARs")
    merged: dict[str, bytes] = {}
    common: dict[str, bytes] | None = None
    for path in paths:
        if declaration_id(path) != "rustedwarfare.original-rmlui":
            raise ValueError(f"Not a RmlUi plugin: {path}")
        entries = archive_entries(path)
        non_native = {name: data for name, data in entries.items() if not name.startswith("META-INF/natives/")}
        if common is not None and common != non_native:
            raise ValueError(f"Conflicting RmlUi non-native contents: {path}")
        common = non_native
        for name, data in entries.items():
            if name in merged and merged[name] != data:
                raise ValueError(f"Conflicting RmlUi entry: {name} in {path}")
            merged[name] = data
    missing = RMLUI_NATIVES - merged.keys()
    if missing:
        raise ValueError(f"RmlUi desktop archives missing JNI libraries: {sorted(missing)}")
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for name, data in sorted(merged.items()):
            archive.writestr(name, data)
    return output


def verify_game_all(output: Path) -> None:
    """核对嵌套身份和两套原生 UI 的平台库，供本地与 Actions 共用。"""
    outer = archive_entries(output)
    index_path = f"{BUNDLED_PREFIX}index.txt"
    names = outer[index_path].decode("utf-8").splitlines()
    if len(names) != len(set(names)) or set(names) != {f"{plugin_id}.jar" for plugin_id in EXPECTED_IDS}:
        raise ValueError(f"game-all nested plugin index mismatch: {names}")
    declarations = set()
    for name in names:
        nested = outer[f"{BUNDLED_PREFIX}{name}"]
        declarations.add(declaration_id(nested, name))
        if name == "rustedwarfare.original-rmlui.jar":
            missing = RMLUI_NATIVES - archive_entries(nested).keys()
            if missing:
                raise ValueError(f"nested RmlUi plugin missing JNI libraries: {sorted(missing)}")
        if name == "rustedwarfare.librocket.jar":
            missing = LIBROCKET_NATIVES - archive_entries(nested).keys()
            if missing:
                raise ValueError(f"nested libRocket plugin missing JNI libraries: {sorted(missing)}")
    if declarations != EXPECTED_IDS:
        raise ValueError(f"game-all plugin declarations mismatch: {sorted(declarations)}")


def build(game: Path, plugins: list[Path], rmlui: list[Path], output: Path,
          modular: Path | None = None) -> None:
    """完整校验后原子替换整包，可同时产出含独立插件的目录式 ZIP。"""
    if not game.is_file():
        raise FileNotFoundError(game)
    inputs = {path.resolve() for path in [game, *plugins, *rmlui]}
    outputs = [output] + ([modular] if modular else [])
    if any(path.resolve() in inputs for path in outputs) or len({path.resolve() for path in outputs}) != len(outputs):
        raise ValueError("Output must not overwrite an input or another output")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="game-all-", dir=output.parent) as temporary:
        merged_rmlui = Path(temporary) / "RmlUi-libRocket.jar"
        merge_rmlui(rmlui, merged_rmlui)
        plugin_paths = plugins + [merged_rmlui]
        declarations = [declaration_id(path, str(path)) for path in plugin_paths]
        if len(declarations) != len(EXPECTED_IDS) or set(declarations) != EXPECTED_IDS:
            raise ValueError(f"game-all plugins mismatch: expected {sorted(EXPECTED_IDS)}, got {sorted(declarations)}")
        nested = {f"{declaration_id(path)}.jar": path.read_bytes() for path in plugin_paths}
        candidate = Path(temporary) / "game-all.jar"
        with zipfile.ZipFile(game) as source, zipfile.ZipFile(candidate, "w", compression=zipfile.ZIP_DEFLATED) as target:
            for item in source.infolist():
                if item.filename.startswith(BUNDLED_PREFIX):
                    continue
                target.writestr(item, source.read(item))
            index = "\n".join(sorted(nested)) + "\n"
            target.writestr(f"{BUNDLED_PREFIX}index.txt", index.encode("utf-8"))
            for name, data in sorted(nested.items()):
                target.writestr(f"{BUNDLED_PREFIX}{name}", data)
        verify_game_all(candidate)
        if modular:
            modular.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="modular-", dir=modular.parent) as modular_temp:
                modular_candidate = Path(modular_temp) / "desktop-modular.zip"
                with zipfile.ZipFile(modular_candidate, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                    archive.write(game, "game-lib.jar")
                    for name, data in sorted(nested.items()):
                        archive.writestr(f"plugins/{name}", data)
                modular_candidate.replace(modular)
        candidate.replace(output)


def main() -> None:
    """解析已构建的游戏、插件及各架构 JNI 输入。"""
    parser = argparse.ArgumentParser()
    parser.add_argument("--game", type=Path, required=True)
    parser.add_argument("--plugin", type=Path, action="append", default=[])
    parser.add_argument("--rmlui", type=Path, action="append", default=[])
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--modular", type=Path)
    args = parser.parse_args()
    build(args.game, args.plugin, args.rmlui, args.output, args.modular)


if __name__ == "__main__":
    main()
