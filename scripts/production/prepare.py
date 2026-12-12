"""Create a NEW private pair of production installs. Never uses launcher account files."""

import argparse
import hashlib
import io
import json
import os
import re
import shutil
import socket
import subprocess
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
ROOT = REPO / "build" / "production"
MC, NF, PROFILE = ("1.21.1", "neoforge-21.1.264", "Trinity-1.21.1")


def project_version():
    gradle = (REPO / "build.gradle.kts").read_text(encoding="utf-8")
    match = re.search(r'(?m)^\s*version\s*=\s*"([^"]+)"', gradle)
    if not match:
        raise ValueError("Cannot determine current Gradle project version")
    return match.group(1)


def digest(path, algorithm="sha256"):
    with path.open("rb") as file:
        return hashlib.file_digest(file, algorithm).hexdigest()


def read_json(path):
    return json.loads(path.read_bytes())


def report(path, value):
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def clone(source, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)


def wins(rules, flags=None):
    if not rules:
        return True
    result = False
    for rule in rules:
        os_rule = rule.get("os", {})
        if os_rule.get("name", "windows") != "windows" or os_rule.get(
            "arch", "amd64"
        ) not in ("amd64", "x86_64"):
            continue
        if any(
            (
                (flags or {}).get(k, False) != v
                for k, v in rule.get("features", {}).items()
            )
        ):
            continue
        result = rule["action"] == "allow"
    return result


def coordinate(name):
    group, artifact, version, *classifier = name.split(":")
    filename = "-".join([artifact, version, *classifier]) + ".jar"
    return Path(*group.split("."), artifact, version, filename)


def profile_path(client, name):
    return client / "versions" / name / (name + ".json")


def instance_path(label):
    if not re.fullmatch("[A-Za-z0-9][A-Za-z0-9_-]{0,47}", label):
        raise ValueError("instance name must be a single short path component")
    return ROOT / "instances" / label


def libs_for(meta):
    return [lib for lib in meta["libraries"] if wins(lib.get("rules"))]


def check_artifact(path, artifact):
    if (
        not path.is_file()
        or path.stat().st_size != artifact["size"]
        or digest(path, "sha1") != artifact["sha1"]
    ):
        raise ValueError(f"packaged library failed size or SHA-1 verification: {path}")


def fabric_tree(data):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        meta = json.loads(archive.read("fabric.mod.json"))
        children = [
            fabric_tree(archive.read(entry["file"])) for entry in meta.get("jars", [])
        ]
    return {
        "id": meta["id"],
        "version": meta["version"],
        "sha256": hashlib.sha256(data).hexdigest(),
        "depends": meta.get("depends", {}),
        "included": children,
    }


def environment(temp):
    temp.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    for key in [
        "JAVA_TOOL_OPTIONS",
        "JDK_JAVA_OPTIONS",
        "_JAVA_OPTIONS",
        "CLASSPATH",
        "MOD_CLASSES",
    ]:
        env.pop(key, None)
    env.update(TMP=str(temp), TEMP=str(temp))
    return env


def select_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def prepare(args):
    external_root = os.environ.get("TRINITY_E2E")
    if not external_root:
        raise RuntimeError("TRINITY_E2E must name the external dependency root")
    e2e = Path(external_root).expanduser().resolve()
    run = instance_path(args.name)
    run.mkdir(parents=True, exist_ok=False)
    client, server, artifacts = (run / "client", run / "server", run / "artifacts")
    libs_root = REPO / "trinity-runtime-neoforge/build/libs"
    VERSION = project_version()

    def artifact(explicit, directory, pattern):
        if explicit:
            return explicit
        matches = sorted(directory.glob(pattern.format(version=VERSION)))
        if len(matches) != 1:
            raise FileNotFoundError(
                f"expected one current-version artifact {pattern.format(version=VERSION)} in {directory}; found {len(matches)}"
            )
        return matches[0]

    chosen = [
        artifact(
            args.installer,
            REPO / "trinity-installer/build/libs",
            "trinity-installer-{version}-all.jar",
        ),
        artifact(args.runtime, libs_root, "trinity-runtime-{version}-all.jar"),
        artifact(args.locator, libs_root, "trinity-early-locator-{version}-all.jar"),
    ]
    installer, runtime, locator = [artifacts / p.name for p in chosen]
    for src, dest in zip(chosen, (installer, runtime, locator)):
        clone(src, dest)
    manifest = {
        "artifacts": {p.name: digest(p) for p in (installer, runtime, locator)},
        "mods": {},
    }
    with zipfile.ZipFile(installer) as jar:
        if not b"--early-locator" in jar.read(
            "org/trinityloader/installer/InstallerMain.class"
        ):
            raise ValueError("Installer lacks --early-locator support")
    with zipfile.ZipFile(locator) as jar:
        if (
            not "META-INF/services/net.neoforged.neoforgespi.locating.IDependencyLocator"
            in jar.namelist()
        ):
            raise ValueError("Locator service descriptor missing")
    original = e2e / "dotmc"
    for ver in (MC, NF):
        clone(profile_path(original, ver), profile_path(client, ver))
    vanilla = read_json(profile_path(client, MC))
    neoforge = read_json(profile_path(client, NF))
    with zipfile.ZipFile(e2e / "neoforge-installer.jar") as jar:
        if not neoforge == json.loads(jar.read("version.json")):
            raise ValueError(
                "Installed NeoForge profile differs from installer version.json"
            )
        install = json.loads(jar.read("install_profile.json"))
    if not neoforge["inheritsFrom"] == MC:
        raise ValueError("Unexpected Minecraft parent in NeoForge profile")
    vanilla_jar = client / "versions" / MC / (MC + ".jar")
    clone(original / "versions" / MC / vanilla_jar.name, vanilla_jar)
    check_artifact(vanilla_jar, vanilla["downloads"]["client"])
    for dest, old in ((client, original), (server, e2e / "server")):
        for path in (old / "libraries").rglob("*"):
            rel = path.relative_to(old / "libraries")
            if path.is_file() and rel.parts[:2] not in [
                ("org", "trinityloader"),
                ("org", "tomlj"),
                ("org", "antlr4-runtime"),
            ]:
                clone(path, dest / "libraries" / rel)
    verified = {}
    for lib in [*libs_for(vanilla), *libs_for(neoforge), *install["libraries"]]:
        spec = lib["downloads"]["artifact"]
        rel = Path(spec["path"])
        for side in (client, server):
            path = side / "libraries" / rel
            if (
                not path.exists()
                and side == client
                and (lib in libs_for(vanilla) + libs_for(neoforge))
            ):
                external = e2e / "server/libraries" / rel
                if not external.exists():
                    raise FileNotFoundError(rel)
                clone(external, path)
            if path.exists():
                check_artifact(path, spec)
                verified[f"{side.name}/{rel.as_posix()}"] = spec["sha1"]
    for side in (client, server):
        for k in ["MC_SLIM", "MC_EXTRA", "MC_SRG", "PATCHED"]:
            ref = install["data"][k][side.name].strip("[]")
            p = side / "libraries" / coordinate(ref)
            with zipfile.ZipFile(p) as jar:
                if jar.testzip():
                    raise ValueError(f"corrupt NeoForge processor output: {p}")
            verified[f"{side.name}/{coordinate(ref).as_posix()}"] = digest(p, "sha1")
    report(run / "verified-libraries.json", verified)
    if not (
        not (client / "mods").exists() and (not profile_path(client, PROFILE).exists())
    ):
        raise ValueError("Expected pristine client before installing Trinity")
    java = shutil.which("java")
    tmp = run / "tmp"
    cli = [
        java,
        "-Djava.io.tmpdir=" + tmp.as_posix(),
        "-jar",
        str(installer),
        "--cli",
        str(client),
        VERSION,
        MC,
        "--production",
        NF,
        "--runtime-mod",
        str(runtime),
        "--early-locator",
        str(locator),
    ]
    with (run / "install.log").open("w", encoding="utf-8") as log:
        log.write(subprocess.list2cmdline(cli) + "\n")
        log.flush()
        subprocess.run(
            cli,
            cwd=run,
            env=environment(tmp),
            stdout=log,
            stderr=subprocess.STDOUT,
            check=True,
        )
    profile = read_json(profile_path(client, PROFILE))
    if not (profile["inheritsFrom"] == NF and "mainClass" not in profile):
        raise ValueError(
            "Installed Trinity profile does not inherit NeoForge correctly"
        )
    for p in (runtime, locator):
        installed = client / "mods" / p.name
        if not digest(installed) == manifest["artifacts"][p.name]:
            raise ValueError("Installed artifact does not match its source")
        clone(installed, server / "mods" / p.name)
    manifest["profile"] = profile
    manifest["installer_library_paths"] = {
        lib["name"]: {
            "path": str(coordinate(lib["name"])),
            "sha256": digest(client / "libraries" / coordinate(lib["name"])),
        }
        for lib in profile["libraries"]
    }
    manifest["verified_library_entries"] = len(verified)
    clone(vanilla_jar, client / "versions" / PROFILE / (PROFILE + ".jar"))
    lock = read_json(REPO / "trinity-runtime-neoforge/gradle/real-mods.json")
    real_mods_dir = REPO / "trinity-runtime-neoforge/build/real-mods"
    expected_mods = {
        "appleskin",
        "clumps",
        "fabric-api",
        "ferrite-core",
        "jade",
        "mouse-tweaks",
    }
    if args.chunky:
        expected_mods.add("chunky")
    if not expected_mods.issubset(lock):
        raise ValueError("real-mods.json is missing a required fixed mod")
    for name in sorted(expected_mods):
        pin = lock[name]
        src = real_mods_dir / (name + ".jar")
        if not src.is_file():
            raise FileNotFoundError(f"required real mod is missing: {src}")
        actual_sha512 = digest(src, "sha512")
        if actual_sha512 != pin["sha512"]:
            raise ValueError(
                f"SHA-512 mismatch for {name}: expected {pin['sha512']}, got {actual_sha512}"
            )
        if name in ("mouse-tweaks", "chunky"):
            mod_info = {
                "id": name.replace("-", ""),
                "loader": "forge",
                "sha256": digest(src),
                "version": pin["version"],
            }
        else:
            mod_info = fabric_tree(src.read_bytes())
            if mod_info["version"] != pin["version"]:
                raise ValueError(f"Unexpected Fabric version for {name}")
        mod_info["sha512"] = actual_sha512
        manifest["mods"][name] = mod_info
        for side in (client, server):
            clone(src, side / "mods" / src.name)
    port = args.port or select_port()
    manifest["loopback_port"] = port
    eula = (e2e / "server/eula.txt").read_text(encoding="utf-8", errors="replace")
    if [
        line.strip() for line in eula.splitlines() if line.strip().startswith("eula=")
    ] != ["eula=true"]:
        raise ValueError("Expected an existing server with accepted EULA")
    (server / "eula.txt").write_text("eula=true\n")
    settings = [
        "server-ip=127.0.0.1",
        f"server-port={port}",
        "online-mode=false",
        "enforce-secure-profile=false",
        "enable-rcon=false",
        "enable-query=false",
        "enable-status=true",
        "broadcast-console-to-ops=false",
        "level-name=alpha-world",
        "level-seed=42",
        "level-type=minecraft:flat",
        "generate-structures=false",
        'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}]}',
        "gamemode=survival",
        "difficulty=normal",
        "spawn-protection=0",
        "max-players=2",
        "view-distance=4",
        "simulation-distance=4",
        "motd=Trinity local packaged Alpha",
    ]
    (server / "server.properties").write_text("\n".join(settings) + "\n")
    (client / "options.txt").write_text(
        "onboardAccessibility:false\nskipMultiplayerWarning:true\nrenderDistance:4\nsimulationDistance:5\nmaxFps:40\nfullscreen:false\n"
    )
    (client / "config").mkdir(exist_ok=True)
    (client / "config/neoforge-client.toml").write_text("showLoadWarnings = false\n")
    report(run / "install-manifest.json", manifest)
    print(
        f"Installed {PROFILE} -> {NF} -> {MC}; verified {len(verified)} library/processor entries."
    )
    print(f"New offline server 127.0.0.1:{port}; evidence {run}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("name")
    parser.add_argument("--chunky", action="store_true")
    parser.add_argument("--port", type=int)
    for artifact in ("installer", "runtime", "locator"):
        parser.add_argument("--" + artifact, type=Path)
    prepare(parser.parse_args())
