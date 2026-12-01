"""Test the deployed JPO source using SDK doubles."""
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parent
java = shutil.which("java")
if not java:
    raise SystemExit("JDK 17+ is required")
stubs = sorted(str(p) for p in (root / "tests/stubs").rglob("*.java"))
with tempfile.TemporaryDirectory(prefix="ecr-single-method-") as output:
    subprocess.run([java, "-m", "jdk.compiler/com.sun.tools.javac.Main", "--release", "8",
                    "-d", output, *stubs, str(root / "jpo/sdxEcrNumbering_mxJPO.java"),
                    str(root / "tests/JpoOnlyNumberingTest.java")], check=True)
    subprocess.run([java, "-cp", output, "JpoOnlyNumberingTest"], check=True)
