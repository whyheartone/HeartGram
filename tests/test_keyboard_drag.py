from test_hg4_visuals import JAVA, run_fixture


def test_drag_direction_and_release_threshold(tmp_path):
    source = (JAVA / "app/heartgram/chat/KeyboardDrag.java").read_text(encoding="utf-8")
    start = source.index("    static boolean shouldHide(")
    decision = source[start:source.index("\n    }", start) + 6]
    run_fixture(tmp_path, "class Fixture {" + decision + """
        public static void main(String[] args) {
            assert !shouldHide(0, 0);
            assert !shouldHide(.05f, .01f);
            assert !shouldHide(.34f, 0);
            assert shouldHide(.35f, 0);
            assert shouldHide(.15f, .003f);
            assert !shouldHide(.50f, -.003f);
            assert shouldHide(1, 0);
        }
    }""")
