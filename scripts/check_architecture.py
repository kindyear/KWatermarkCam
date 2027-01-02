"""Run from any working directory with Python 3. No Android SDK required."""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1] / "app/src/main/java/cn/kindyear/kwatermarkcam"
forbidden = {
    "domain": ("android.", "androidx.", "core.", "data.", "feature.", "navigation.", "di."),
    "core": ("feature.", "navigation."),
    "data": ("feature.", "navigation."),
    "feature": ("java.net.HttpURLConnection", "java.io.FileOutputStream", "androidx.room."),
}
errors = []
sources = list(root.rglob("*.kt"))
if not sources:
    sys.exit("Android source root missing")
for file in sources:
    relative = file.relative_to(root)
    code = file.read_text(encoding="utf-8")
    for name in re.findall(r"^import\s+([\w.*]+)", code, re.M):
        short = name.removeprefix("cn.kindyear.kwatermarkcam.")
        if short.startswith(forbidden.get(relative.parts[0], ())):
            errors.append(f"{relative}: disallowed dependency {name}")
common = Path(__file__).resolve().parents[1] / "shared/src/commonMain/kotlin/cn/kindyear/kwatermarkcam"
shared = list(common.rglob("*.kt"))
if not shared:
    sys.exit("Shared source root missing")
for file in shared:
    relative = file.relative_to(common)
    for name in re.findall(r"^import\s+([\w.*]+)", file.read_text(encoding="utf-8"), re.M):
        short = name.removeprefix("cn.kindyear.kwatermarkcam.")
        platform = ("java.", "javax.", "android.", "platform.", "kotlinx.cinterop.", "feature.", "data.", "di.", "navigation.")
        if short.startswith(platform) or (name.startswith("androidx.") and
                (relative.parts[0] != "ui" or not name.startswith("androidx.compose."))):
            errors.append(f"shared/{relative}: disallowed dependency {name}")
print(f"Checked {len(sources)} Android and {len(shared)} shared Kotlin production files")
if errors:
    sys.exit("\n".join(errors))
