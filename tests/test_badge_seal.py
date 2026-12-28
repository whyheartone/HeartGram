"""The inline developer seal uses two independently tinted, square layers."""
import re
import xml.etree.ElementTree as ET

from test_hg4_websupport import JAVA, SUPPORT


def test_developer_seal_keeps_its_aspect_ratio_in_icon_packs():
    sheet = (SUPPORT / "HeartGramBadgeSheet.java").read_text("utf-8")
    heading = sheet.split("private static void addHeading(", 1)[1].split("static CharSequence title(", 1)[0]
    assert 'boolean developer = "developer".equals(info.kind);' in sheet
    assert "addHeading(root, heading, developer, ink, provider)" in sheet
    assert heading.index("if (developer)") < heading.index("heading.setSpan(")
    assert "span.recolorDrawable = false" in heading
    assert "Theme.key_featuredStickers_addButton, provider" in heading
    assert "Theme.key_featuredStickers_buttonText, provider" in heading

    # ColoredImageSpan.setSize uses a square. A 15 × 16 pack replacement used
    # to compress both the tick and its outline into those bounds.
    layers = re.findall(r"getDrawable\(R\.drawable\.(\w+)\)", heading)
    assert len(set(layers)) == 2
    packs = (JAVA / "app/exteraless/icons/BaseIconPacks.java").read_text("utf-8")
    for name in layers:
        variants = re.findall(rf"map\.put\(R\.drawable\.{name},\s*R\.drawable\.(\w+)\)", packs)
        for variant in [name, *variants]:
            vector = ET.parse(JAVA.parent / f"res/drawable/{variant}.xml").getroot()
            android = "{http://schemas.android.com/apk/res/android}"
            assert vector.attrib[android+"width"] == vector.attrib[android+"height"], variant
            assert vector.attrib[android+"viewportWidth"] == vector.attrib[android+"viewportHeight"], variant
