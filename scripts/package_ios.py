"""Package a device Release build for signing by the recipient."""
import plistlib
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from release import ROOT, read_properties, validate_version


def package(app):
    version, code = validate_version(read_properties())
    with (app / "Info.plist").open("rb") as stream:
        info = plistlib.load(stream)
    if (info["CFBundleIdentifier"], info["CFBundleShortVersionString"],
            info["CFBundleVersion"], info["CFBundleSupportedPlatforms"]) != (
            "cn.kindyear.kwatermarkcam.ios", version, str(code), ["iPhoneOS"]):
        raise ValueError("Expected a matching KWatermarkCam iPhoneOS device build")
    if (app / "embedded.mobileprovision").exists() or (app / "_CodeSignature").exists():
        raise ValueError("Refusing to publish local signing material")
    subprocess.run(["xcrun", "lipo", str(app / info["CFBundleExecutable"]), "-verify_arch", "arm64"], check=True)
    out = ROOT / "release-assets"
    out.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory() as folder:
        shutil.copytree(app, Path(folder) / "Payload" / app.name, symlinks=True)
        subprocess.run(["zip", "-qry", str(out / f"KWatermarkCam-v{version}-iOS-unsigned.ipa"),
                        "Payload"], cwd=folder, check=True)


if __name__ == "__main__":
    package(Path(sys.argv[1]))
