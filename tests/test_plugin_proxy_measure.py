import runpy
from pathlib import Path
from types import SimpleNamespace

import pytest


CLASSES = (Path(__file__).resolve().parents[1] / "TMessagesProj/src/main/python"
           / "extera_utils/classes.py")
MEASURE_KEY = "onMeasure|*"


def test_builtin_super_preserves_plugin_measure_specs(monkeypatch):
    base = runpy.run_path(str(CLASSES))["Base"]
    calls = []
    monkeypatch.setitem(base.onMeasure.__globals__, "_invoke_super",
                        lambda *args: calls.append(args))

    class SettingsRow(base):
        def onMeasure(self, width, height):
            super().onMeasure(width, 68)

    info = SimpleNamespace(dispatch={MEASURE_KEY: SettingsRow.onMeasure})
    SettingsRow.__extera_proxy_info__ = info
    proxy = object()

    SettingsRow().__extera_dispatch__(MEASURE_KEY, proxy, 300, 0)

    assert calls == [(info, proxy, MEASURE_KEY, (300, 68))]


def test_measure_error_reaches_java_super_fallback():
    base = runpy.run_path(str(CLASSES))["Base"]

    class BrokenSettingsRow(base):
        def onMeasure(self, width, height):
            raise RuntimeError("could not measure")

    BrokenSettingsRow.__extera_proxy_info__ = SimpleNamespace(
        dispatch={MEASURE_KEY: BrokenSettingsRow.onMeasure})

    with pytest.raises(RuntimeError, match="could not measure"):
        BrokenSettingsRow().__extera_dispatch__(MEASURE_KEY, object(), 300, 0)


@pytest.mark.parametrize("event", ["onAttachedToWindow", "onDetachedFromWindow"])
def test_builtin_super_reaches_android_view_lifecycle(monkeypatch, event):
    base = runpy.run_path(str(CLASSES))["Base"]
    calls = []
    monkeypatch.setitem(base.onMeasure.__globals__, "_invoke_super",
                        lambda *args: calls.append(args))

    class PluginView(base):
        def onAttachedToWindow(self):
            super().onAttachedToWindow()

        def onDetachedFromWindow(self):
            super().onDetachedFromWindow()

    key = event + "|*"
    info = SimpleNamespace(dispatch={key: getattr(PluginView, event)})
    PluginView.__extera_proxy_info__ = info
    proxy = object()

    PluginView().__extera_dispatch__(key, proxy)

    assert calls == [(info, proxy, key, ())]


def test_animation_listener_supports_both_callback_shapes():
    base = runpy.run_path(str(CLASSES))["Base"]
    calls = []
    animation = object()
    key = "onAnimationEnd|*"

    class LegacyListener(base):
        def on_animation_end(self, animator):
            calls.append((animator,))

    class ReverseAwareListener(base):
        def on_animation_end(self, animator, is_reverse):
            calls.append((animator, is_reverse))

    for listener in (LegacyListener, ReverseAwareListener):
        listener.__extera_proxy_info__ = SimpleNamespace(
            dispatch={key: listener.on_animation_end})
        listener().__extera_dispatch__(key, object(), animation, True)

    assert calls == [(animation,), (animation, True)]
