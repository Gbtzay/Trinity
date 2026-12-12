"""Launch packaged JVMs directly from their installed release metadata on Windows."""

import argparse
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import time
import uuid
import zipfile
from pathlib import Path

from prepare import (
    MC,
    NF,
    PROFILE,
    ROOT,
    coordinate,
    digest,
    environment,
    instance_path,
    libs_for,
    profile_path,
    read_json,
    report,
    wins,
)


def jvm(side, early):
    local_services = "http://127.0.0.1:9"
    return [
        "-Xms384m",
        "-Xmx4G",
        "-XX:ActiveProcessorCount=6",
        "-Dfile.encoding=UTF-8",
        "-Djava.io.tmpdir=" + (side / "tmp").as_posix(),
        "-Duser.home=" + (side / "home").as_posix(),
        "-Dtrinity.earlyMixin=" + str(early).lower(),
        "-Dtrinity.prod=true",
        "-Dterminal.jline=false",
        "-Dterminal.ansi=false",
        "-Dminecraft.api.session.host=" + local_services,
        "-Dminecraft.api.services.host=" + local_services,
        "-Dhttp.proxyHost=127.0.0.1",
        "-Dhttp.proxyPort=9",
        "-Dhttps.proxyHost=127.0.0.1",
        "-Dhttps.proxyPort=9",
        "-Dhttp.nonProxyHosts=localhost|127.*|[::1]",
    ]


def expand(spec, flags, variables):
    result = []
    for arg in spec:
        if isinstance(arg, dict):
            if not wins(arg.get("rules"), flags):
                continue
            arg = arg["value"]
        for text in arg if isinstance(arg, list) else [arg]:
            result.append(re.sub("\\$\\{(\\w+)}", lambda m: variables[m[1]], text))
    return result


def client_args(client, port, pair, early):
    if not (ROOT / "assets-verified.json").is_file():
        raise ValueError("Run assets.py before launching")
    vanilla, base, child = (
        read_json(profile_path(client, v)) for v in (MC, NF, PROFILE)
    )
    if not (child["inheritsFrom"], base["inheritsFrom"], base["mainClass"]) == (
        NF,
        MC,
        "cpw.mods.bootstraplauncher.BootstrapLauncher",
    ):
        raise ValueError("Invalid client profile inheritance or bootstrap class")
    libs = {}
    for layer in (vanilla, base, child):
        for lib in libs_for(layer):
            group, artifact, _ver, *classifier = lib["name"].split(":")
            libs[group, artifact, *classifier] = (
                client / "libraries" / coordinate(lib["name"])
            )
    files = [*libs.values(), client / "versions" / PROFILE / (PROFILE + ".jar")]
    missing = [str(p) for p in files if not p.is_file()]
    if missing:
        raise FileNotFoundError(missing)
    natives = client / "natives"
    natives.mkdir(exist_ok=True)
    for (group, _artifact, *classifier), p in libs.items():
        if classifier == ["natives-windows"]:
            with zipfile.ZipFile(p) as archive:
                for name in archive.namelist():
                    if name.endswith(".dll") and ("/x64/" in name or "/" not in name):
                        dest = natives / Path(name).name
                        if not dest.exists():
                            dest.write_bytes(archive.read(name))
    player = "TrinityAlpha"
    offline_uuid = uuid.UUID(
        bytes=hashlib.md5(("OfflinePlayer:" + player).encode()).digest(), version=3
    )
    variables = {
        "auth_player_name": player,
        "version_name": PROFILE,
        "game_directory": client.as_posix(),
        "assets_root": (ROOT / "assets").as_posix(),
        "assets_index_name": vanilla["assetIndex"]["id"],
        "auth_uuid": offline_uuid.hex,
        "auth_access_token": "0",
        "clientid": "0",
        "auth_xuid": "0",
        "user_type": "legacy",
        "version_type": "release",
        "resolution_width": "854",
        "resolution_height": "480",
        "natives_directory": natives.as_posix(),
        "launcher_name": "Trinity-Packaged-Acceptance",
        "launcher_version": "1",
        "classpath": os.pathsep.join(p.as_posix() for p in files),
        "library_directory": (client / "libraries").as_posix(),
        "classpath_separator": os.pathsep,
        "quickPlayPath": (client / "quickPlay/log.json").as_posix(),
        "quickPlayMultiplayer": f"127.0.0.1:{port}",
    }
    flags = {
        "has_custom_resolution": True,
        "has_quick_plays_support": pair,
        "is_quick_play_multiplayer": pair,
    }
    vm, game = ([], [])
    for layer in (vanilla, base, child):
        vm.extend(expand(layer["arguments"].get("jvm", []), flags, variables))
        game.extend(expand(layer["arguments"].get("game", []), flags, variables))
    smoke = (
        "-Dtrinity.clientSmokeMultiplayer=true"
        if pair
        else "-Dtrinity.clientSmoke=true"
    )
    return [*jvm(client, early), smoke, *vm, base["mainClass"], *game]


def server_args(server, mode, out, early):
    argsfile = server / "libraries/net/neoforged/neoforge/21.1.264/win_args.txt"
    packaged = argsfile.read_text()
    if not "--launchTarget forgeserver" in packaged:
        raise ValueError("Expected NeoForge dedicated server launch target")
    for path in re.findall("libraries/[^\\s;]+\\.jar", packaged):
        if not (server / path).is_file():
            raise FileNotFoundError(server / path)
    args = jvm(server, early)
    if mode == "pair":
        args.append("-Dtrinity.clientSmokeMultiplayer=true")
    if mode == "gametest":
        args += [
            "-Dneoforge.gameTestServer=true",
            "-Dneoforge.enabledGameTestNamespaces=trinity",
            "-Dtrinity.strictRealMods=true",
        ]
    with (out / "server.args.txt").open("w", encoding="utf-8") as handle:
        handle.write("\n".join(args) + "\n@" + argsfile.as_posix() + "\n--nogui\n")
    return [*args, "@" + argsfile.as_posix(), "--nogui"]


def argsfile(file, args):
    file.write_text(
        "\n".join('"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"' for s in args)
        + "\n",
        encoding="utf-8",
    )


def text(path):
    return path.read_text(encoding="utf-8", errors="replace") if path.is_file() else ""


def cache_state(side):
    cache = side / ".trinity/cache"
    return {
        "cache_exists": cache.exists(),
        "remapped_count": len(list((cache / "remapped").glob("*.jar"))),
        "game_jars": {
            p.name: {"sha256": digest(p), "mtime_ns": p.stat().st_mtime_ns}
            for p in (cache / "game-intermediary").glob("*-intermediary.jar")
        },
        "staged_jars": {
            p.name: {"sha256": digest(p), "mtime_ns": p.stat().st_mtime_ns}
            for p in (cache / "gamelib").glob("*.jar")
        },
        "remapped_jars": {
            p.name: {"sha256": digest(p), "mtime_ns": p.stat().st_mtime_ns}
            for p in (cache / "remapped").glob("*.jar")
        },
    }


def start(side, out, args):
    for d in ("tmp", "home"):
        (side / d).mkdir(exist_ok=True)
    dest = out / (side.name + ".console.log")
    with dest.open("wb") as log:
        proc = subprocess.Popen(
            [shutil.which("java"), *args],
            cwd=side,
            env=environment(side / "tmp"),
            stdin=subprocess.PIPE,
            stdout=log,
            stderr=subprocess.STDOUT,
        )
    print(f"{side.name} PID {proc.pid}; console {dest}", flush=True)
    return proc


def stop(proc, side):
    if proc.poll() is not None:
        return "self_exit"
    if side == "server":
        try:
            proc.stdin.write(b"stop\n")
            proc.stdin.flush()
        except (BrokenPipeError, OSError):
            pass
        action = "console_stop"
    else:
        subprocess.run(
            [
                "powershell.exe",
                "-NoProfile",
                "-Command",
                f"(Get-Process -Id {proc.pid}).CloseMainWindow()",
            ],
            capture_output=True,
            timeout=10,
            check=False,
        )
        action = "window_close"
    try:
        proc.wait(timeout=45)
        return action
    except subprocess.TimeoutExpired:
        proc.kill()
        proc.wait(timeout=15)
        return "forced_after_" + action


def await_server(proc, console, port):
    end = time.monotonic() + 210
    while time.monotonic() < end:
        log = text(console)
        if proc.poll() is not None:
            raise RuntimeError(f"server exited {proc.returncode} before ready")
        if re.search("Done \\([\\d.]+s\\)!", log) and "P5_GAME_READY" in log:
            with socket.create_connection(("127.0.0.1", port), timeout=3):
                return
        time.sleep(0.5)
    raise TimeoutError("dedicated server readiness timeout")


def forge_checks(side, log, chunky, response=""):
    def initialized(mod):
        return log.count(f"[TrinityForge] Initialized Forge mod '{mod}' via ")

    checks = {
        "Mouse Tweaks client only": initialized("mousetweaks") == int(side == "client"),
        "Chunky initialization count matches scenario": initialized("chunky")
        == int(chunky),
        "No Forge initialization failures": "[TrinityForge] Failed to initialize"
        not in log,
    }
    if side == "server":
        checks["Mouse Tweaks explicitly skipped"] = (
            "Skipped client-only Forge mod 'mousetweaks'" in log
        )
        checks["Clean server shutdown"] = (
            "Exception stopping the server" not in log
            and "Exception stopping server" not in log
        )
        if chunky:
            checks["chunky help responded once"] = (
                response.count("Chunky Commands") == 1 and "chunky start" in response
            )
    return checks


def run(args):
    instance = instance_path(args.name)
    manifest = read_json(instance / "install-manifest.json")
    chunky = "chunky" in manifest["mods"]
    command_offset = None
    if not re.fullmatch("[A-Za-z0-9_-]+", args.label):
        raise ValueError("invalid log label")
    out = instance / "runs" / args.label
    out.mkdir(parents=True, exist_ok=False)
    port = manifest["loopback_port"]
    server, client = (instance / "server", instance / "client")
    procs, shutdown, errors = ({}, {}, [])
    mode, early = (args.mode, not args.late_control)
    sides = (
        [client] if mode == "menu" else [server, client] if mode == "pair" else [server]
    )
    cache_before = {side.name: cache_state(side) for side in sides}
    try:
        for side in sides:
            for basename, sha in manifest["artifacts"].items():
                if (
                    basename.startswith(("trinity-runtime-", "trinity-early-locator-"))
                    and digest(side / "mods" / basename) != sha
                ):
                    raise ValueError(f"Artifact changed: {basename}")
            for name, entry in manifest["mods"].items():
                if not digest(side / "mods" / (name + ".jar")) == entry["sha256"]:
                    raise ValueError("Mod digest differs from install manifest")
        if mode != "menu":
            settings = text(server / "server.properties")
            for line in [
                "server-ip=127.0.0.1",
                "online-mode=false",
                f"server-port={port}",
                "enable-rcon=false",
                "enable-query=false",
            ]:
                if not line in settings.splitlines():
                    raise ValueError("Missing required loopback server property")
            with socket.socket() as sock:
                sock.bind(("127.0.0.1", port))
            procs["server"] = start(server, out, server_args(server, mode, out, early))
            if mode == "gametest":
                procs["server"].wait(timeout=240)
            else:
                await_server(procs["server"], out / "server.console.log", port)
                if mode == "pair" and chunky:
                    command_offset = (out / "server.console.log").stat().st_size
                    procs["server"].stdin.write(b"chunky help\n")
                    procs["server"].stdin.flush()
                print("Verified dedicated server ready on loopback", flush=True)
        if mode in ("pair", "menu"):
            packed = client_args(client, port, mode == "pair", early)
            file = out / "client.args.txt"
            argsfile(file, packed)
            procs["client"] = start(client, out, ["@" + file.as_posix()])
            procs["client"].wait(timeout=240)
    except (
        OSError,
        ValueError,
        KeyError,
        RuntimeError,
        subprocess.SubprocessError,
        KeyboardInterrupt,
    ) as exc:
        errors.append(str(exc) or type(exc).__name__)
    finally:
        for side in ("client", "server"):
            if side in procs:
                shutdown[side] = stop(procs[side], side)
                procs[side].stdin.close()
                for name in ["latest.log", "debug.log"]:
                    log = instance / side / "logs" / name
                    if log.exists():
                        shutil.copy2(log, out / (side + "." + name))
    markers = {}
    for side, proc in procs.items():
        if proc.returncode or shutdown[side].startswith("forced"):
            errors.append(f"{side} exit={proc.returncode} shutdown={shutdown[side]}")
        log = text(out / (side + ".console.log"))
        wanted = ["P4_LOAD_COMPLETE"]
        if early:
            wanted += ["Fabric shim degradations: 0"]
        if early:
            wanted += [
                "Queued 'clumps.mixins.json'",
                "Skipped early-queued 'clumps.mixins.json'",
                "Queued 'ferritecore.fastmap.mixin.json'",
                "Skipped early-queued 'ferritecore.fastmap.mixin.json'",
                "Queued 'jade.mixins.json'",
                "Skipped early-queued 'jade.mixins.json'",
            ]
        if side == "server" and mode != "gametest":
            wanted += ["P5_GAME_READY", "All dimensions are saved"]
        if mode == "pair":
            if side == "client":
                wanted += [
                    "Multiplayer smoke: loopback world joined",
                    "sent trinity:smoke (magic=0x72554d)",
                    "sent trinity:smoke (magic=0x72554e)",
                    "Multiplayer smoke PASS: ferritecore FastMap active",
                    "Multiplayer smoke PASS: jade client active",
                    "Multiplayer smoke PASS: mousetweaks forge active",
                    "Multiplayer smoke PASS: fabric client assets readable & 0 core degradations",
                    "Multiplayer smoke PASS: appleskin:exhaustion applied (value=2.625)",
                ]
            else:
                wanted += [
                    "TrinityAlpha joined the game",
                    "received trinity:smoke (magic=0x72554d), set server exhaustion=1.375",
                    "Bridge smoke payload received (magic=0x72554e) - C2S round trip OK",
                    "received trinity:smoke (magic=0x72554e), set server exhaustion=2.625",
                ]
        if mode == "menu":
            wanted += ["Client smoke: stopping client after load complete"]
        if mode == "gametest":
            wanted += ["All ", "required tests passed"]
        markers[side] = {m: m in log for m in wanted}
        if mode == "pair":
            response = ""
            if side == "server" and command_offset is not None:
                with (out / "server.console.log").open("rb") as console:
                    console.seek(command_offset)
                    response = console.read().decode("utf-8", errors="replace")
            markers[side].update(forge_checks(side, log, chunky, response))
        if (
            "Multiplayer smoke FAILED:" in log
            or "Encountered an unexpected exception" in log
            or (not all(markers[side].values()))
        ):
            errors.append(f"{side} missing evidence or explicit smoke failure")
    results = {
        "mode": mode,
        "early_mixin": early,
        "port": port,
        "started_pids": {k: v.pid for k, v in procs.items()},
        "exits": {k: v.returncode for k, v in procs.items()},
        "shutdown": shutdown,
        "markers": markers,
        "cache_before": cache_before,
        "cache_after": {s.name: cache_state(s) for s in sides},
        "errors": errors,
    }
    report(out / "outcome.json", results)
    print(json.dumps(results, indent=2), flush=True)
    return 1 if errors else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("name")
    parser.add_argument("label")
    parser.add_argument("mode", choices=["pair", "menu", "server", "gametest"])
    parser.add_argument(
        "--late-control",
        action="store_true",
        help="Diagnostic control only. Disables early registration.",
    )
    sys.exit(run(parser.parse_args()))
