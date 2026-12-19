from pathlib import Path

CATALOG = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main/assets/hg-fonts.tsv"


def test_font_catalog():
    ids = {}
    for line in CATALOG.read_text(encoding="utf-8").splitlines():
        key, name, category, cyrillic, *files = line.split("\t")
        assert 1 < int(key) < 900000100 and key not in ids
        ids[key] = name
        assert category in {"Sans Serif", "Serif", "Display", "Handwriting", "Monospace"}
        assert cyrillic in ("0", "1")
        assert 1 <= len(files) <= 8
        for path in files:
            assert path.startswith(("ofl/", "ufl/", "apache/"))
            assert ".." not in path and path.endswith((".ttf", ".otf"))
    assert [ids[str(i)] for i in range(2, 12)] == [
        "Inter", "Roboto", "Montserrat", "Open Sans", "Nunito",
        "Lobster", "Rubik", "Oswald", "Raleway", "Manrope",
    ]
