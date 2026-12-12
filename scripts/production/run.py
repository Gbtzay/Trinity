"""Run the Windows production baseline, optionally with Forge Chunky."""

import argparse
import platform
import re
import subprocess
import sys
import zipfile
from pathlib import Path

from distribution import verify
from prepare import REPO, digest, instance_path, project_version, read_json, report

HERE = Path(__file__).resolve().parent
SIDES = ("server", "client")


def check_round(result, logs):
    errors = list(result["errors"])
    for side in SIDES:
        markers = result["markers"].get(side, {})
        if result["exits"].get(side) != 0 or not markers or not all(markers.values()):
            errors.append(f"{side}: missing evidence or abnormal exit")
        log = logs[side]
        counts = re.findall(r"Fabric shim degradations: (\d+)", log)
        if not counts or any(map(int, counts)) or "[Trinity] degraded:" in log:
            errors.append(f"{side}: missing or nonzero core degradation report")
    return errors


def check_cache(cold, warm):
    errors = []
    for side in SIDES:
        if cold["cache_before"][side]["cache_exists"]:
            errors.append(f"{side}: expected fresh instance")
        expected = cold["cache_after"][side]
        for key in ("game_jars", "staged_jars", "remapped_jars"):
            if not expected[key]:
                errors.append(f"{side}: no {key} generated")
            for stage in ("cache_before", "cache_after"):
                if warm[stage][side][key] != expected[key]:
                    errors.append(f"{side}: {key} changed at warm {stage}")
    return errors


def execute(name, chunky=False, dist=None):
    instance = instance_path(name)
    if instance.exists():
        raise FileExistsError(f"Choose a new instance name: {instance}")
    summary = {
        "platform": platform.platform(),
        "python": platform.python_version(),
        "java": subprocess.check_output(
            ["java", "-version"], stderr=subprocess.STDOUT, text=True, errors="replace"
        ).splitlines()[0],
        "rounds": {},
        "errors": [],
    }
    git = subprocess.run(
        ["git", "-C", str(REPO), "rev-parse", "HEAD"],
        capture_output=True,
        text=True,
        check=False,
    )
    summary["commit"] = git.stdout.strip() or None
    summary["scripts_sha256"] = {p.name: digest(p) for p in HERE.glob("*.py")}

    def invoke(script, *args):
        subprocess.run([sys.executable, str(HERE / script), *args], check=True)

    try:
        version = project_version()
        summary["version"] = version
        options = ["--chunky"] if chunky else []
        if dist is not None:
            summary["distribution"] = verify(dist, version)
            for flag, artifact in (
                ("installer", "installer"),
                ("runtime", "runtime"),
                ("locator", "early-locator"),
            ):
                options.extend(
                    [f"--{flag}", str(dist / f"trinity-{artifact}-{version}-all.jar")]
                )
        invoke("assets.py")
        invoke("prepare.py", name, *options)
        manifest = read_json(instance / "install-manifest.json")
        if ("chunky" in manifest["mods"]) != chunky:
            raise ValueError("Installed mods do not match selected Chunky scenario")
        summary["artifacts"] = manifest["artifacts"]
        if dist is not None and any(
            summary["distribution"].get(filename) != sha
            for filename, sha in summary["artifacts"].items()
        ):
            raise ValueError("Installed components differ from verified distribution")
        summary["mods"] = {k: v["version"] for k, v in manifest["mods"].items()}
        for label in ("cold", "warm"):
            folder = instance / "runs" / label
            try:
                invoke("launch.py", name, label, "pair")
            finally:
                if (folder / "outcome.json").exists():
                    summary["rounds"][label] = read_json(folder / "outcome.json")
            logs = {
                side: (folder / f"{side}.console.log").read_text(
                    encoding="utf-8", errors="replace"
                )
                for side in SIDES
            }
            summary["errors"].extend(check_round(summary["rounds"][label], logs))
            if summary["errors"]:
                break
        if not summary["errors"]:
            summary["errors"].extend(check_cache(**summary["rounds"]))
    except (
        OSError,
        subprocess.CalledProcessError,
        ValueError,
        KeyError,
        zipfile.BadZipFile,
    ) as exc:
        summary["errors"].append(str(exc))
    summary["passed"] = not summary["errors"]
    if instance.is_dir():
        report(instance / "summary.json", summary)
        print(instance / "summary.json")
    for error in summary["errors"]:
        print(error, file=sys.stderr)
    return 0 if summary["passed"] else 1


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("name")
    parser.add_argument(
        "--dist",
        type=Path,
        help="Use a verified release directory instead of Gradle outputs",
    )
    parser.add_argument(
        "--chunky", action="store_true", help="Test seven mods including Chunky"
    )
    args = parser.parse_args()
    sys.exit(execute(args.name, args.chunky, args.dist))
