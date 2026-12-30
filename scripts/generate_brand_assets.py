"""Export the README icon from the Android vector without modifying app resources."""
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"


def export_icon():
    source = ET.parse(ROOT / "app/src/main/res/drawable/ic_app.xml").getroot()
    svg = ET.Element("svg", xmlns="http://www.w3.org/2000/svg",
                     viewBox=f"0 0 {source.get(ANDROID+'viewportWidth')} {source.get(ANDROID+'viewportHeight')}",
                     width="108", height="108")
    for group in source.iter("group"):
        for key, default in (("scaleX", 1), ("scaleY", 1), ("translateX", 0),
                             ("translateY", 0), ("rotation", 0)):
            if float(group.get(ANDROID + key, default)) != default:
                raise ValueError("Export requires a vector without group transforms")
    for item in source.iter("path"):
        path = ET.SubElement(svg, "path", fill=item.get(ANDROID + "fillColor", "none"))
        if item.get(ANDROID + "fillType") == "evenOdd":
            path.set("fill-rule", "evenodd")
        for name, attr in (("strokeColor", "stroke"), ("strokeWidth", "stroke-width"),
                           ("strokeLineCap", "stroke-linecap"), ("strokeLineJoin", "stroke-linejoin")):
            value = item.get(ANDROID + name)
            if value:
                path.set(attr, value)
        path.set("d", item.attrib[ANDROID + "pathData"])
    ET.indent(svg)
    (ROOT / "docs/assets/app-icon.svg").write_text(ET.tostring(svg, encoding="unicode") + "\n")


if __name__ == "__main__":
    export_icon()
