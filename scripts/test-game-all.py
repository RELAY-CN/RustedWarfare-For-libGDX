#!/usr/bin/env python3
"""以真实 ZIP IO 验证整包发布、独立目录、失败保全和架构完整性。"""

import importlib.util
import tempfile
import unittest
import zipfile
from pathlib import Path

spec = importlib.util.spec_from_file_location("game_all", Path(__file__).with_name("create-game-all.py"))
game_all = importlib.util.module_from_spec(spec)
spec.loader.exec_module(game_all)


class GameAllTest(unittest.TestCase):
    """合成插件声明保留生产归档结构，不依赖游戏素材或 JNI 执行。"""

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.game = self.archive("game.jar", {"META-INF/MANIFEST.MF": b"Main-Class: Game\n", "Game.class": b"game"})
        self.plugins = []
        for identifier in sorted(game_all.EXPECTED_IDS - {"rustedwarfare.original-rmlui"}):
            extra = {name: b"native" for name in game_all.LIBROCKET_NATIVES} if identifier.endswith("librocket") else {}
            self.plugins.append(self.plugin(identifier, identifier + ".jar", extra))
        self.rmlui = [self.plugin("rustedwarfare.original-rmlui", f"rmlui-{index}.jar", {name: b"native"})
                      for index, name in enumerate(sorted(game_all.RMLUI_NATIVES))]
        self.output = self.root / "new" / "game-all.jar"

    def archive(self, name, entries):
        path = self.root / name
        with zipfile.ZipFile(path, "w") as archive:
            for entry, content in entries.items():
                archive.writestr(entry, content)
        return path

    def plugin(self, identifier, name, extra):
        return self.archive(name, {f"{game_all.DECLARATION_PREFIX}Entry.properties": f"id={identifier}\n".encode(),
                                   "Entry.class": b"plugin", **extra})

    def test_complete_bundle_and_modular_layout(self):
        modular = self.root / "downloads" / "desktop-modular.zip"
        game_all.build(self.game, self.plugins, self.rmlui, self.output, modular)
        game_all.verify_game_all(self.output)
        with zipfile.ZipFile(modular) as archive:
            self.assertEqual({"game-lib.jar", *(f"plugins/{item}.jar" for item in game_all.EXPECTED_IDS)}, set(archive.namelist()))
            self.assertEqual(self.game.read_bytes(), archive.read("game-lib.jar"))
        self.assertEqual(["game-all.jar"], sorted(path.name for path in self.output.parent.iterdir()))

    def test_duplicate_plugin_rejected_and_existing_output_preserved(self):
        self.output.parent.mkdir()
        self.output.write_bytes(b"previous good release")
        with self.assertRaisesRegex(ValueError, "plugins mismatch"):
            game_all.build(self.game, self.plugins + self.plugins[:1], self.rmlui, self.output)
        self.assertEqual(b"previous good release", self.output.read_bytes())

    def test_missing_native_rejected(self):
        replacement = self.plugin("rustedwarfare.original-rmlui", "missing.jar", {})
        with self.assertRaisesRegex(ValueError, "missing JNI"):
            game_all.build(self.game, self.plugins, [replacement, *self.rmlui[1:]], self.output)
        self.assertFalse(self.output.exists())

    def test_conflicting_classes_rejected(self):
        with zipfile.ZipFile(self.rmlui[0], "a") as archive:
            archive.writestr("OnlyOnePlatform.class", b"one")
        with zipfile.ZipFile(self.rmlui[1], "a") as archive:
            archive.writestr("OnlyOnePlatform.class", b"two")
        with self.assertRaisesRegex(ValueError, "Conflicting RmlUi"):
            game_all.build(self.game, self.plugins, self.rmlui, self.output)

    def test_input_overwrite_rejected(self):
        original = self.game.read_bytes()
        with self.assertRaisesRegex(ValueError, "overwrite"):
            game_all.build(self.game, self.plugins, self.rmlui, self.game)
        self.assertEqual(original, self.game.read_bytes())

    def test_missing_librocket_native_rejected(self):
        plugins = [self.plugin("rustedwarfare.librocket", "empty-rocket.jar", {}) if "librocket" in path.name else path
                   for path in self.plugins]
        with self.assertRaisesRegex(ValueError, "libRocket plugin missing JNI"):
            game_all.build(self.game, plugins, self.rmlui, self.output)


if __name__ == "__main__":
    unittest.main()
