"""Rebuild the bundled workspace screens using the locked SalesDrone web dependencies."""
import argparse
import shutil
import subprocess
import tempfile
from pathlib import Path

REVISION = "e514979f37d3a0b85568a6ffbef7199d4ee5895d"
ROOT = Path(__file__).resolve().parent
DEST = ROOT.parent / "mobile/src/main/assets/workspace"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--cache", type=Path, help="Dedicated reusable build directory")
parser.add_argument("--parent", default="https://github.com/theharithsa/SalesDrone.git")
args = parser.parse_args()
with tempfile.TemporaryDirectory() as temp:
    cache = args.cache.resolve() if args.cache else Path(temp)
    source = cache / "workspace-source"
    if not source.exists():
        subprocess.run(["git", "clone", "--no-checkout", args.parent, source], check=True)
    subprocess.run(["git", "checkout", "--detach", REVISION], cwd=source, check=True)
    if subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=no"], cwd=source).strip():
        raise SystemExit("Build from a clean SalesDrone source checkout.")
    subprocess.run(["npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund"], cwd=source, check=True)
    web = source / "apps/web"
    for name in ["index.html", "entry.tsx", "bridge.ts", "demo.ts", "Worksheet.tsx", "Devices.tsx", "LeadTools.tsx", "binary.ts", "mobile.css", "vite.config.mjs"]:
        target = web / "android-workspace" / name
        target.parent.mkdir(exist_ok=True)
        shutil.copyfile(ROOT / name, target)
    # Preview local demo workbooks with the same parser and mapping form as a live import.
    # Generate a sibling so the upstream module and its relative imports stay intact.
    with (ROOT / "offline-import-preview.patch").open("rb") as patch:
        subprocess.run(["patch", "-s", "-o", "AndroidImportPage.tsx", "ImportPage.tsx"],
                       cwd=web / "src/features", stdin=patch, check=True)
    subprocess.run([source / "node_modules/.bin/vite", "build", "--config", "vite.config.mjs"],
                   cwd=web / "android-workspace", check=True)
    output = web / "android-workspace/dist"
    shutil.copyfile(source / "LICENSE", output / "SalesDrone-LICENSE.txt")
    if DEST.exists():
        shutil.rmtree(DEST)
    shutil.copytree(output, DEST)
