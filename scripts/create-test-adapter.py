#!/usr/bin/env python3
"""Create a packaging-only adapter fixture; it cannot run in an IDE."""
import io
import sys
import zipfile
from pathlib import Path

if len(sys.argv) != 2:
    raise SystemExit("Usage: create-test-adapter.py OUTPUT.zip")

inner = io.BytesIO()
with zipfile.ZipFile(inner, "w") as jar:
    jar.writestr("META-INF/plugin.xml", "<idea-plugin><id>dev.knapshots.intellij</id></idea-plugin>")
output = Path(sys.argv[1])
output.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(output, "w") as archive:
    archive.writestr("knapshots-test-adapter/lib/test-adapter.jar", inner.getvalue())
