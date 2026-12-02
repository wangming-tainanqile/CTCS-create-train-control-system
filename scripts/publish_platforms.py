#!/usr/bin/env python3
"""Upload the CTCS Train Control jar to CurseForge and/or Modrinth.

Credentials are read from the environment; nothing is stored in this file.

    CURSEFORGE_TOKEN      CurseForge API token (作者中心 -> API Tokens)
    CURSEFORGE_PROJECT_ID CurseForge project id (数字)
    MODRINTH_TOKEN        Modrinth personal access token (mrp_...)
    MODRINTH_PROJECT_ID   Modrinth project id (8 位 base62)

Usage (可从任意目录运行，jar 与 CHANGELOG 均相对脚本所在仓库定位):
    python D:/Project/CSTC/scripts/publish_platforms.py
    python D:/Project/CSTC/scripts/publish_platforms.py --platforms modrinth
    python D:/Project/CSTC/scripts/publish_platforms.py --version 1.1.8 --dry-run
"""

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

VERSION = "1.1.8"
JAR_NAME = "cstc-1.0.0.jar"
GAME_VERSION = "1.21.1"
LOADER = "neoforge"
CHANGELOG_MD = "CHANGELOG.md"
REPO_ROOT = Path(__file__).resolve().parent.parent


def read_changelog(version: str) -> str:
    text = (REPO_ROOT / CHANGELOG_MD).read_text(encoding="utf-8")
    match = re.search(
        r"^## v?" + re.escape(version) + r"\b.*?(?=^## |\Z)",
        text,
        re.MULTILINE | re.DOTALL,
    )
    if not match:
        raise RuntimeError(f"CHANGELOG.md 中找不到 v{version} 段落")
    return match.group(0).strip()


def multipart(fields: dict, files: dict):
    boundary = "----CSTC" + uuid.uuid4().hex
    body = bytearray()
    for name, value in fields.items():
        body += (
            f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n'
            f"{value}\r\n"
        ).encode("utf-8")
    for name, (filename, data) in files.items():
        body += (
            f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; '
            f'filename="{filename}"\r\n'
            "Content-Type: application/java-archive\r\n\r\n"
        ).encode("utf-8")
        body += data + b"\r\n"
    body += f"--{boundary}--\r\n".encode("utf-8")
    return bytes(body), f"multipart/form-data; boundary={boundary}"


def request(url: str, headers: dict, data: bytes | None = None, method: str | None = None):
    req = urllib.request.Request(url, headers=headers, data=data, method=method)
    try:
        with urllib.request.urlopen(req, timeout=120) as response:
            return response.status, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")
        raise RuntimeError(f"HTTP {exc.code} {url}\n{detail}") from exc


def upload_curseforge(jar: Path, version: str, changelog: str) -> None:
    token = os.environ.get("CURSEFORGE_TOKEN")
    project = os.environ.get("CURSEFORGE_PROJECT_ID")
    if not token or not project:
        raise RuntimeError("缺少 CURSEFORGE_TOKEN 或 CURSEFORGE_PROJECT_ID")

    version_ids = []
    try:
        _, raw = request(
            "https://minecraft.curseforge.com/api/game/versions",
            {"X-Api-Token": token, "Accept": "application/json"},
        )
        for entry in json.loads(raw):
            if entry.get("name") == GAME_VERSION:
                version_ids.append(entry["id"])
        print(f"[CurseForge] {GAME_VERSION} 版本 id: {version_ids}")
    except Exception as exc:  # 回退到版本名，仍能提交
        print(f"[CurseForge] 版本 id 查询失败，改用版本名: {exc}", file=sys.stderr)

    metadata = {
        "changelog": changelog,
        "changelogType": "markdown",
        "displayName": f"CTCS Train Control v{version}",
        "releaseType": "release",
    }
    if version_ids:
        metadata["gameVersions"] = version_ids
    else:
        metadata["gameVersionNames"] = [GAME_VERSION, LOADER]
    metadata["relations"] = {
        "projects": [{"slug": "create", "type": "requiredDependency"}]
    }

    body, content_type = multipart(
        {"metadata": json.dumps(metadata, ensure_ascii=False)},
        {"file": (jar.name, jar.read_bytes())},
    )
    status, raw = request(
        f"https://minecraft.curseforge.com/api/projects/{project}/upload-file",
        {"X-Api-Token": token, "Content-Type": content_type},
        body,
    )
    print(f"[CurseForge] HTTP {status}: {raw}")


def upload_modrinth(jar: Path, version: str, changelog: str) -> None:
    token = os.environ.get("MODRINTH_TOKEN")
    project = os.environ.get("MODRINTH_PROJECT_ID")
    if not token or not project:
        raise RuntimeError("缺少 MODRINTH_TOKEN 或 MODRINTH_PROJECT_ID")

    data = {
        "project_id": project,
        "name": f"CTCS Train Control v{version}",
        "version_number": version,
        "changelog": changelog,
        "dependencies": [],
        "game_versions": [GAME_VERSION],
        "version_type": "release",
        "loaders": [LOADER],
        "featured": False,
        "file_parts": ["file"],
        "primary_file": "file",
        "environment": "client_and_server",
    }
    body, content_type = multipart(
        {"data": json.dumps(data, ensure_ascii=False)},
        {"file": (jar.name, jar.read_bytes())},
    )
    status, raw = request(
        "https://api.modrinth.com/v2/version",
        {
            "Authorization": token,
            "User-Agent": "wangming-tainanqile/CTCS-create-train-control-system/1.1.8",
            "Content-Type": content_type,
        },
        body,
    )
    print(f"[Modrinth] HTTP {status}: {raw}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, default=REPO_ROOT / "build" / "libs" / JAR_NAME)
    parser.add_argument("--version", default=VERSION)
    parser.add_argument(
        "--platforms", nargs="+", choices=("curseforge", "modrinth"),
        default=("curseforge", "modrinth"),
    )
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    jar = args.jar if args.jar.is_absolute() else REPO_ROOT / args.jar
    jar = jar.resolve()
    if not jar.is_file():
        raise SystemExit(f"找不到 jar: {jar}（可用 --jar 指定绝对路径）")

    changelog = read_changelog(args.version)
    print(f"jar: {jar}\n版本: {args.version}\n更新日志:\n{changelog}\n")

    if args.dry_run:
        print("dry-run：未发起任何网络请求")
        return 0

    failed = False
    for platform in args.platforms:
        try:
            if platform == "curseforge":
                upload_curseforge(jar, args.version, changelog)
            else:
                upload_modrinth(jar, args.version, changelog)
        except Exception as exc:
            failed = True
            print(f"[{platform}] 发布失败: {exc}", file=sys.stderr)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
