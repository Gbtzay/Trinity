import unittest
from copy import deepcopy
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

from launch import await_server, cache_state, forge_checks
from run import SIDES, check_cache, check_round


class ForgeTests(unittest.TestCase):
    chunky = "[TrinityForge] Initialized Forge mod 'chunky' via org.popcraft.chunky.ChunkyForge\n"
    mouse = "[TrinityForge] Initialized Forge mod 'mousetweaks' via MouseTweaksForge\n"
    skipped = "[TrinityForge] Skipped client-only Forge mod 'mousetweaks' on dedicated server\n"
    help_text = "Chunky Commands\nchunky start - Start a new task"

    def test_six_mod_control(self):
        self.assertTrue(all(forge_checks("server", self.skipped, False).values()))
        self.assertTrue(all(forge_checks("client", self.mouse, False).values()))
        self.assertFalse(
            all(forge_checks("client", self.mouse + self.chunky, False).values())
        )

    def test_chunky_both_sides(self):
        self.assertTrue(
            all(forge_checks("client", self.mouse + self.chunky, True).values())
        )
        self.assertTrue(
            all(
                forge_checks(
                    "server", self.skipped + self.chunky, True, self.help_text
                ).values()
            )
        )

    def test_missing_or_duplicate_initialization(self):
        for copies in (0, 2):
            self.assertFalse(
                all(
                    forge_checks(
                        "client", self.mouse + self.chunky * copies, True
                    ).values()
                )
            )

    def test_command_response_must_be_new_and_complete(self):
        for response in ("", "Chunky Commands", self.help_text * 2, "Unknown command"):
            with self.subTest(response=response):
                log = self.skipped + self.chunky + self.help_text
                self.assertFalse(
                    all(forge_checks("server", log, True, response).values())
                )

    def test_server_rejects_client_mod_or_stop_error(self):
        for extra in (self.mouse, "Exception stopping the server"):
            self.assertFalse(
                all(forge_checks("server", self.skipped + extra, False).values())
            )


class AcceptanceTests(unittest.TestCase):
    def setUp(self):
        self.logs = dict.fromkeys(SIDES, "[Trinity] Fabric shim degradations: 0")
        self.result = {
            "errors": [],
            "exits": dict.fromkeys(SIDES, 0),
            "markers": {s: {"joined": True} for s in SIDES},
        }
        cache = {
            s: {
                k: {"a.jar": {"sha256": "abc", "mtime_ns": 1}}
                for k in ("remapped_jars", "game_jars", "staged_jars")
            }
            for s in SIDES
        }
        self.cold = {
            "cache_before": {s: {"cache_exists": False} for s in SIDES},
            "cache_after": cache,
        }
        self.warm = {"cache_before": deepcopy(cache), "cache_after": deepcopy(cache)}

    def test_success(self):
        self.assertFalse(check_round(self.result, self.logs))
        self.assertFalse(check_cache(self.cold, self.warm))

    def test_missing_marker(self):
        self.result["markers"]["client"]["joined"] = False
        self.assertTrue(check_round(self.result, self.logs))

    def test_process_failures(self):
        self.result["errors"].append("readiness timeout")
        self.assertTrue(check_round(self.result, self.logs))
        self.result["errors"].clear()
        self.result["exits"]["server"] = 1
        self.assertTrue(check_round(self.result, self.logs))

    def test_late_degradation(self):
        for extra in ("Fabric shim degradations: 1", "[Trinity] degraded: example"):
            with self.subTest(extra=extra):
                logs = dict(self.logs, client=self.logs["client"] + "\n" + extra)
                self.assertTrue(check_round(self.result, logs))

    def test_cache_change_with_same_count(self):
        self.warm["cache_after"]["client"]["remapped_jars"]["a.jar"]["sha256"] = "def"
        self.assertTrue(check_cache(self.cold, self.warm))

    def test_empty_cache(self):
        for state in (self.cold["cache_after"], *self.warm.values()):
            state["server"]["game_jars"].clear()
        self.assertTrue(check_cache(self.cold, self.warm))

    def test_remapped_content_is_hashed(self):
        with TemporaryDirectory() as root:
            side = Path(root)
            jar = side / ".trinity/cache/remapped/example.jar"
            jar.parent.mkdir(parents=True)
            jar.write_bytes(b"first")
            before = cache_state(side)
            jar.write_bytes(b"other")
            after = cache_state(side)
            self.assertEqual(before["remapped_count"], after["remapped_count"])
            self.assertNotEqual(
                before["remapped_jars"][jar.name]["sha256"],
                after["remapped_jars"][jar.name]["sha256"],
            )

    def test_server_readiness_timeout(self):
        with (
            patch("launch.time.monotonic", side_effect=[0, 211]),
            self.assertRaises(TimeoutError),
        ):
            await_server(Mock(), Path("unused"), 0)

    def test_missing_degradation_summary(self):
        self.logs["server"] = "P4_LOAD_COMPLETE"
        self.assertTrue(check_round(self.result, self.logs))

    def test_cold_start_must_be_fresh(self):
        self.cold["cache_before"]["server"]["cache_exists"] = True
        self.assertTrue(check_cache(self.cold, self.warm))
