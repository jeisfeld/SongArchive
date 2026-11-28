#!/usr/bin/env python3
"""Run the site's Word chord importer from its original CLI path."""

from pathlib import Path
from runpy import run_path


if __name__ == "__main__":
    importer = Path(__file__).resolve().parents[1] / "web/admin/chord-import/import_chants.py"
    run_path(str(importer))["main"](default_variants=Path(__file__).with_name("chant-variants.json"))
