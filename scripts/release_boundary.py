#!/usr/bin/env python3
# Release boundary checks report locations and rule names, never matched secrets.
import argparse
import re
import subprocess
import sys
from pathlib import Path

PATTERNS = {
    "private-key": re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----|MIIBVAIB[A-Za-z0-9+/=]{30,}"),
    "access-token": re.compile(r"(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{50,}|sk-(?:cp-)?[A-Za-z0-9_-]{40,}|AKIA[A-Z0-9]{16})"),
    "host-home": re.compile(r"/Users/[A-Za-z0-9._-]+/|[A-Za-z]:\\Users\\[A-Za-z0-9._-]+\\"),
}
PRIVATE_PATHS = (".worktrees/", ".superpowers/", ".codex/", ".claude/", "graphify-out/")
GENERATED_PARTS = {"node_modules", "target", "dist", "__pycache__"}
CONFIG_EXT = {".yml", ".yaml", ".properties", ".toml"}
CREDENTIAL_KEY = re.compile(r"(?i)^(?:password|passwd|pass|client-secret|api-key|secret-key|access-key-secret|private-key)\s*[:=]\s*(.*?)\s*$")

def findings(name, data):
    result = []
    path = Path(name)
    if any(name.startswith(p) for p in PRIVATE_PATHS) or GENERATED_PARTS.intersection(path.parts):
        result.append((name, 0, "runtime-path"))
    if path.name == ".env" or (path.name.startswith(".env.") and not path.name.endswith(".example")):
        result.append((name, 0, "runtime-env"))
    if path.suffix in {".pem", ".key", ".p12", ".jks", ".keystore", ".hprof", ".pid", ".dump", ".sqlite", ".db", ".mp3", ".wav", ".webm", ".mp4", ".zip"}:
        result.append((name, 0, "private-file"))
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError:
        return result
    for number, line in enumerate(text.splitlines(), 1):
        for rule, pattern in PATTERNS.items():
            if pattern.search(line):
                result.append((name, number, rule))
        if path.suffix in CONFIG_EXT and not line.lstrip().startswith("#"):
            match = CREDENTIAL_KEY.match(line.strip())
            if match:
                value = match[1].strip().strip(chr(34)).strip(chr(39))
                if value and not value.startswith((chr(36) + "{", "@")):
                    result.append((name, number, "literal-config-credential"))
    return result

def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args])

def current(root):
    names = git(root, "ls-files", "-z", "--cached", "--others", "--exclude-standard").split(b"\0")
    for raw in dict.fromkeys(n for n in names if n):
        name = raw.decode("utf-8")
        path = root / name
        if not path.exists():
            continue
        if path.is_symlink():
            yield (name, 0, "tracked-symlink-review")
            continue
        yield from findings(name, path.read_bytes())

def history(root):
    # Scan every reachable blob once; old revisions must pass too.
    objects = {}
    for line in git(root, "rev-list", "--objects", "--all").decode().splitlines():
        parts = line.split(" ", 1)
        if len(parts) == 2:
            objects.setdefault(parts[0], parts[1])
    hashes = list(objects)
    data = git_batch(root, hashes)
    offset = 0
    for sha in hashes:
        end = data.index(b"\n", offset)
        header = data[offset:end].decode().split()
        size = int(header[2])
        offset = end + 1
        blob = data[offset:offset + size]
        offset += size + 1
        if header[1] == "blob":
            for name, line, rule in findings(objects[sha], blob):
                yield (sha[:12] + ":" + name, line, rule)

def git_batch(root, hashes):
    proc = subprocess.run(["git", "-C", str(root), "cat-file", "--batch"],
                          input=("\n".join(hashes) + "\n").encode(),
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    return proc.stdout

def main():
    parser = argparse.ArgumentParser(description="Check publishable paths, host references and high-confidence credential patterns.")
    parser.add_argument("repository", nargs="?", default=str(Path(__file__).resolve().parents[1]))
    parser.add_argument("--history", action="store_true", help="Also scan all reachable historical blobs.")
    args = parser.parse_args()
    root = Path(args.repository).resolve()
    issues = list(current(root))
    if args.history:
        issues += list(history(root))
    for name, line, rule in sorted(set(issues)):
        print(f"{name}:{line}: {rule}")
    print(f"release boundary: {'FAIL' if issues else 'PASS'} ({len(set(issues))} findings; pattern checks are not an exhaustive secret audit)")
    return 1 if issues else 0

if __name__ == "__main__":
    sys.exit(main())
