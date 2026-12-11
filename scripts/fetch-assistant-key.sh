#!/usr/bin/env bash
# Run explicitly before building; never enable shell tracing around credentials.
set +x
set -euo pipefail
repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
python3 -I - "$repo_root" <<'PY'
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import urllib.request

GIST_URL = "https://gist.github.com/SHSLabs/d99bbdbb44d64fe624bb3cda938eb7f9"


def main():
    token = os.environ.get("GH_TOKEN", "")
    if not token or any(not "!" <= char <= "~" for char in token):
        raise ValueError("missing token")
    request = urllib.request.Request(
        "https://api.github.com/gists/" + GIST_URL.rsplit("/", 1)[1],
        headers={
            "Authorization": "Bearer " + token,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "assistant-key-loader",
        },
    )
    # Refuse redirects so the GitHub token cannot be forwarded to another host.
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, newurl):
            return None

    with urllib.request.build_opener(NoRedirect).open(request, timeout=30) as response:
        data = json.load(response)
    entry = data.get("files", {}).get("Agnes.txt", {})
    if entry.get("truncated"):
        raise ValueError("truncated gist")
    key = entry.get("content", "").strip()
    if not key or any(not "!" <= char <= "~" for char in key):
        raise ValueError("invalid credential")

    target = Path(sys.argv[1]) / "local.properties"
    if target.is_symlink():
        raise ValueError("symlink target")
    original = target.read_text(encoding="utf-8") if target.exists() else ""
    # Preserve SDK/signing settings; remove the previous property, including continuations.
    kept = []
    skipping = False
    for line in original.splitlines(keepends=True):
        matches = re.match(r"^\s*assistant\.api\.key(?:\s*[:=]|\s|$)", line)
        remove = skipping or matches is not None
        trimmed = line.rstrip("\r\n")
        continued = (len(trimmed) - len(trimmed.rstrip("\\"))) % 2 == 1
        skipping = remove and continued
        if not remove:
            kept.append(line)
    content = "".join(kept)
    if content and not content.endswith(("\n", "\r")):
        content += "\n"
    # Java Properties treats backslashes as escapes.
    content += "assistant.api.key=" + key.replace("\\", "\\\\") + "\n"
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="w", encoding="utf-8", dir=target.parent,
            prefix="local.properties.assistant-", delete=False,
        ) as output:
            temporary = output.name
            os.chmod(temporary, 0o600)
            output.write(content)
            output.flush()
            os.fsync(output.fileno())
        os.replace(temporary, target)
        temporary = None
    finally:
        if temporary is not None:
            os.unlink(temporary)
    print("assistant key loaded (" + str(len(key)) + " chars)")


try:
    main()
except Exception:
    # Never print HTTP bodies, exception details, environment values, or file contents.
    print("Assistant key was not loaded. Check GH_TOKEN access, the gist file, and local.properties permissions.", file=sys.stderr)
    sys.exit(1)
PY
