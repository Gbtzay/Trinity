import unittest
import zipfile
from contextlib import redirect_stderr
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

from distribution import artifacts, collect, verify
from run import execute


class DistributionTests(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name)
        self.dist = self.repo / "dist"
        self.version = "1.0.0-rc.2"
        self.names = artifacts(self.version)
        self.enterContext(patch("distribution.REPO", self.repo))
        (self.repo / "LICENSE").write_bytes(b"license\n")
        for name, module in self.names.items():
            libs = self.repo / module / "build/libs"
            libs.mkdir(exist_ok=True, parents=True)
            with zipfile.ZipFile(libs / name, "w") as jar:
                jar.writestr("META-INF/LICENSE-Trinity.txt", b"license\n")
                jar.writestr("data", name)
        collect(self.dist, self.version)
        self.jar = self.dist / next(iter(self.names))

    def test_collect_does_not_overwrite(self):
        self.assertEqual(set(verify(self.dist, self.version)), set(self.names))
        with self.assertRaises(FileExistsError):
            collect(self.dist, self.version)

    def test_changed_jar(self):
        with zipfile.ZipFile(self.jar, "a") as jar:
            jar.writestr("extra", b"changed")
        with self.assertRaisesRegex(ValueError, "SHA256SUMS"):
            verify(self.dist, self.version)

    def test_missing_license(self):
        with zipfile.ZipFile(self.jar, "w") as jar:
            jar.writestr("data", b"incomplete")
        with self.assertRaisesRegex(ValueError, "license"):
            verify(self.dist, self.version)

    def test_extra_version(self):
        (self.dist / "trinity-runtime-1.0.0-rc.1-all.jar").touch()
        with self.assertRaisesRegex(ValueError, "exactly four"):
            verify(self.dist, self.version)

    def test_wrong_version(self):
        with self.assertRaisesRegex(ValueError, "exactly four"):
            verify(self.dist, "1.0.0")

    def test_duplicate_entry(self):
        manifest = self.dist / "SHA256SUMS.txt"
        manifest.write_bytes(manifest.read_bytes() * 2)
        with self.assertRaisesRegex(ValueError, "SHA256SUMS"):
            verify(self.dist, self.version)

    def test_run_rejects_bad_download_before_launch(self):
        self.jar.write_bytes(b"invalid archive")
        with (
            patch("run.instance_path", return_value=self.repo / "unused"),
            patch("run.project_version", return_value=self.version),
            patch("run.subprocess.check_output", return_value="java 21"),
            patch("run.subprocess.run", return_value=Mock(stdout="abc")) as command,
            redirect_stderr(StringIO()),
        ):
            self.assertEqual(execute("unused", dist=self.dist), 1)
            command.assert_called_once()
            self.assertEqual(command.call_args.args[0][0], "git")
