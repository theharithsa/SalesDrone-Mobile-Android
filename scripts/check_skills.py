"""Check the Android skill catalog and optionally the Git update being delivered."""
import argparse
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SKILLS = ROOT / "skills"


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True)


def check_catalog():
    index = (SKILLS / "README.md").read_text(encoding="utf-8")
    entries = sorted(SKILLS.glob("*/SKILL.md"))
    if not entries:
        sys.exit("Missing repository skills")
    if (ROOT / ".agents/skills").resolve() != SKILLS:
        sys.exit("Restore the .agents/skills link to ../skills")
    for entry in entries:
        name = entry.parent.name
        text = entry.read_text(encoding="utf-8")
        header, divider, body = text.partition("\n---\n")
        if not (header.startswith("---\n") and divider and body.strip()
                and f"name: {name}" in header.splitlines()
                and re.search(r"^description: \S", header, re.M)):
            sys.exit(f"Check skill name, description and instructions in {entry}")
        if f"]({name}/SKILL.md)" not in index:
            sys.exit(f"Add {name} to skills/README.md")
    for doc in [SKILLS / "README.md", *entries]:
        for link in re.findall(r"\]\(([^)]+)\)", doc.read_text(encoding="utf-8")):
            target = link.split("#")[0]
            if target and "://" not in target and not (doc.parent / target).exists():
                sys.exit(f"Broken link in {doc.name}: {link}")
    print(f"Checked {len(entries)} Android skills")


def check_change(revisions):
    paths = git("diff", "--no-renames", "--name-only", "-z", *revisions, "--").split("\0")
    if not any(paths):
        return
    for path in paths:
        if not re.fullmatch(r"skills/[^/]+/(SKILL\.md|references/.+\.md)", path):
            continue
        if not (ROOT / path).is_file():
            continue
        if "/references/" in path:
            owner = SKILLS / Path(path).parts[1] / "SKILL.md"
            if not owner.is_file():
                continue
            links = re.findall(r"\]\(([^)]+)\)", owner.read_text(encoding="utf-8"))
            if not any((owner.parent / link.split("#")[0]).resolve() == (ROOT / path).resolve()
                       for link in links):
                continue
        diff = git("diff", "--no-renames", "-w", "--unified=0", *revisions, "--", path)
        if any(line.startswith(("+", "-")) and not line.startswith(("+++", "---"))
               and line[1:].strip() for line in diff.splitlines()):
            print(f"Updated guidance in {path}")
            return
    sys.exit("Update the relevant skills/<name>/SKILL.md or its reference in this change.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--base", help="Compare HEAD with the merge base of this ref")
    mode.add_argument("--staged", action="store_true", help="Check the Git index against HEAD")
    args = parser.parse_args()
    check_catalog()
    if args.staged:
        check_change(["--cached"])
    elif args.base:
        check_change([git("merge-base", args.base, "HEAD").strip(), "HEAD"])
