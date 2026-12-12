"""Materialize exactly the asset index pinned by the installed 1.21.1 metadata."""

import hashlib
import json
import os
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import urlopen

REPO = Path(__file__).resolve().parents[2]
ROOT = REPO / "build" / "production"
CACHE = Path.home() / ".gradle/caches/neoformruntime/assets"
ASSETS = ROOT / "assets"


def valid(data, info):
    return len(data) == info["size"] and hashlib.sha1(data).hexdigest() == info["sha1"]


def materialize(out, info, sources):
    out.parent.mkdir(exist_ok=True, parents=True)
    for src in [out, *sources]:
        if src.is_file():
            data = src.read_bytes()
            if valid(data, info):
                if src != out:
                    out.write_bytes(data)
                return "already_verified" if src == out else "local_cache"
    for attempt in range(4):
        try:
            with urlopen(info["url"], timeout=35) as response:
                data = response.read()
            if not valid(data, info):
                raise ValueError("asset digest or length differs from pinned metadata")
            tmp = out.with_suffix(".part")
            tmp.write_bytes(data)
            os.replace(tmp, out)
            return "mojang"
        except (OSError, ValueError):
            if attempt == 3:
                raise
            time.sleep(1 + attempt)


def main():
    external_root = os.environ.get("TRINITY_E2E")
    if not external_root:
        raise RuntimeError("TRINITY_E2E must name the external dependency root")
    e2e = Path(external_root).expanduser().resolve() / "dotmc"
    meta = json.loads((e2e / "versions/1.21.1/1.21.1.json").read_bytes())
    idx = meta["assetIndex"]
    index_path = Path("indexes") / (idx["id"] + ".json")
    materialize(
        ASSETS / index_path, idx, [CACHE / index_path, e2e / "assets" / index_path]
    )
    objects = json.loads((ASSETS / index_path).read_bytes())["objects"]
    unique = {o["hash"]: o["size"] for o in objects.values()}

    def get_one(item):
        digest, size = item
        sub = Path("objects") / digest[:2] / digest
        url = f"https://resources.download.minecraft.net/{digest[:2]}/{digest}"
        return materialize(
            ASSETS / sub,
            {"sha1": digest, "size": size, "url": url},
            [CACHE / sub, e2e / "assets" / sub],
        )

    with ThreadPoolExecutor(max_workers=12) as pool:
        sources = Counter(pool.map(get_one, unique.items()))
    result = {
        "index_id": idx["id"],
        "index_sha1": idx["sha1"],
        "named_assets": len(objects),
        "unique_objects": len(unique),
        "unique_bytes": sum(unique.values()),
        "sources": sources,
    }
    (ROOT / "assets-verified.json").write_text(json.dumps(result, indent=2))
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
