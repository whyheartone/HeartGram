import contextlib
import importlib
import sys
import types
from pathlib import Path

import pytest

PYTHON_ROOT = Path(__file__).resolve().parent.parent / "TMessagesProj" / "src" / "main" / "python"


@pytest.fixture(autouse=True)
def _python_path(monkeypatch):
    monkeypatch.syspath_prepend(str(PYTHON_ROOT))
    pkg = types.ModuleType("extera_utils")
    pkg.__path__ = [str(PYTHON_ROOT / "extera_utils")]
    loader_stub = types.ModuleType("extera_utils.plugin_loader")
    loader_stub.current_plugin_id = lambda: None
    loader_stub.engine_java_class = lambda name: None
    loader_stub.plain_java_class = lambda name: False
    loader_stub.guard_java_class = lambda name: True
    loader_stub.require_permission = lambda *a, **k: None
    loader_stub.plugin_frame_owner = lambda: None
    loader_stub.java_runtime_mark = lambda owner: contextlib.nullcontext()
    pkg.plugin_loader = loader_stub
    before = set(sys.modules)
    monkeypatch.setitem(sys.modules, "extera_utils", pkg)
    monkeypatch.setitem(sys.modules, "extera_utils.plugin_loader", loader_stub)
    yield
    for mod_name in list(sys.modules):
        if mod_name not in before:
            sys.modules.pop(mod_name, None)


def test_sdk_version_module_and_java_constant():
    java_constants = (
        Path(__file__).resolve().parent.parent
        / "TMessagesProj" / "src" / "main" / "java"
        / "app" / "exteraless" / "plugins" / "PluginsConstants.java"
    ).read_text(encoding="utf-8")
    assert 'SDK_VERSION = "1.4.6.5"' in java_constants

    sdk_ver = importlib.import_module("_sdk_version")
    assert sdk_ver.__version__ == "1.4.6.5"
    assert sdk_ver.version_str == "1.4.6.5"
    assert sdk_ver.version == (1, 4, 6, 5)
    assert isinstance(sdk_ver.__beta__, bool)


def test_log_utils_surface_and_logger():
    log_utils = importlib.import_module("log_utils")
    captured = []
    logger = log_utils.Logger("demo", show_location=False, _sink=captured.append)
    logger.level = log_utils.LogLevel.DEBUG
    logger.verbose("skip")
    logger.info("hello %s", "world")
    logger.dump({"a": [1, 2, 3]}, label="cfg")
    with logger.timed("work"):
        pass
    assert any("hello world" in line for line in captured)
    assert all("skip" not in line for line in captured)
    assert any("cfg: {'a': [1, 2, 3]}" in line for line in captured)
    assert any("work took" in line for line in captured)

    child = logger.child("sub")
    assert child.tag == "demo.sub"
    assert "{'x': 1}" == log_utils.dump({"x": 1})


def test_base_plugin_1465_additions():
    bp = importlib.import_module("base_plugin")
    logged = []

    class MyPlugin(bp.BasePlugin):
        pass

    plugin = MyPlugin()
    plugin._exteraless_attach("demo_plugin")
    plugin.log = logged.append
    plugin.logger.info("hi %d", 42)
    assert any("hi 42" in line for line in logged)

    cleaned = []
    plugin.register_cleanup(lambda: cleaned.append("done"))
    assert not plugin.stop_event.is_set()
    plugin._exteraless_cleanup_resources()
    assert plugin.stop_event.is_set()
    assert cleaned == ["done"]

    item = bp.MenuItemData(
        menu_type=bp.MenuItemType.MESSAGE_CONTEXT_MENU,
        text="Test",
        on_click=lambda ctx: None,
        on_long_click=lambda ctx: None,
    )
    assert callable(item.on_long_click)
    assert bp.HookFilter.ArgumentIsNull(1).filter_data.arg_index == 1
    assert bp.IntentHookType.BEFORE.value == 0
    assert bp.HookResult(error="boom").error == "boom"
    with pytest.raises(NotImplementedError):
        plugin.hook_call_site(None, None, lambda chain: None)


def test_hook_filter_phase_and_legacy_list_arguments():
    import base_plugin as bp
    class Example(bp.MethodHook):
        @bp.hook_filters(["first", "second"])
        def after_hooked_method(self, param):
            pass
    assert bp._handler_declared_filters(Example(before_filters=["before"])) == {
        "before": ["before"], "after": ["first", "second"]}


def test_single_hook_filter_descriptors():
    import base_plugin as bp
    import json
    cond = bp.HookFilter.ArgumentIsNull(1)
    class Example(bp.MethodHook):
        @bp.hook_filters(after=cond)
        def after_hooked_method(self, param):
            pass
    handler = Example(before_filters=cond)
    assert bp._handler_declared_filters(handler) == {"before": [cond], "after": [cond]}
    raw = bp.BasePlugin()._exteraless_build_filters_json(handler, cond, None, cond)
    assert json.loads(raw) == {"before": [cond.to_dict()] * 2, "after": [cond.to_dict()] * 2}


def test_reference_keywords_priority_and_detach(monkeypatch):
    import base_plugin as bp
    plugin = bp.BasePlugin()
    plugin._exteraless_attach("fixture")
    calls = []
    removed = []
    warnings = []
    def record(*args):
        calls.append(args)
        return "handle"
    def many(*args):
        calls.append(args)
        return '["first","second"]'
    services = types.SimpleNamespace(hookMethod=record, hookAllMethods=many, hookAllConstructors=many,
                                     unhook=removed.append)
    monkeypatch.setattr(bp, "PluginServices", services)
    monkeypatch.setattr(bp, "PythonBridge", types.SimpleNamespace(notePluginFailure=lambda *args: warnings.append(args)))
    member, hook = object(), bp.MethodHook()
    handle = plugin.hook_method(method_or_constructor=member, xposed_hook=hook, priority=None)
    handles = plugin.hook_all_methods(hook_class=member, method_name="render", xposed_hook=hook, priority=None)
    constructors = plugin.hook_all_constructors(hook_class=member, xposed_hook=hook, priority=0)
    assert [args[-2] for args in calls] == [50, 50, 0]
    assert all(args[0] == "fixture" and args[-3] is hook for args in calls)
    handle.unhook()
    handles[0].unhook()
    constructors.unhook()
    assert removed == ["handle", "first", "first", "second"]
    assert warnings == []
    services.hookMethod = lambda *args: None
    services.hookAllMethods = lambda *args: "[]"
    assert plugin.hook_method(member, hook) is None
    assert not plugin.hook_all_methods(member, "missing", hook)
    assert warnings == [("fixture", True), ("fixture", True)]
    with pytest.raises(TypeError):
        plugin.hook_method(member, hook, xposed_hook=hook)


def test_menu_callback_bridge_keeps_tap_and_hold_separate(monkeypatch):
    import base_plugin as bp
    plugin = bp.BasePlugin()
    plugin._exteraless_attach("fixture")
    sent = []
    def register(*args):
        sent.append(args)
        return "menu"
    monkeypatch.setattr(bp, "PythonBridge", types.SimpleNamespace(addMenuItem=register))
    tap, hold = lambda ctx: None, lambda ctx: None
    assert plugin.add_menu_item(bp.MenuItemData(bp.MenuItemType.MESSAGE_CONTEXT_MENU, "Test", tap)) == "menu"
    assert sent[-1][2:] == (tap,)
    item = bp.MenuItemData(bp.MenuItemType.PROFILE_ACTION_MENU, "Profile", tap, on_long_click=hold)
    assert plugin.add_menu_item(menu_item_data=item) == "menu"
    assert sent[-1][2:] == (tap, hold)
    plugin.add_menu_item("DRAWER_MENU", "Drawer", on_click=tap, on_long_click=hold)
    assert sent[-1][2:] == (tap, hold)


def test_stopping_plugin_detaches_queued_callbacks():
    from extera_utils.lifecycle import PluginScope, bind_task
    log = []
    scope = PluginScope("example")
    task = bind_task(log.append, scope=scope)
    task.set_cancel(lambda: log.append("cancelled"))
    once = bind_task(log.append, once=True, scope=scope)
    once("once")
    once("ignored")
    task("active")
    scope.close()
    scope.close()
    task("stale")
    bind_task(log.append, scope=scope)("late")
    assert log == ["once", "active", "cancelled"]


def test_public_elyx_submodule_imports_and_offsets():
    from elyxcore.utils import LazyDict
    from elyxcore.localization import Strings
    from elyxcore.assets import load_data_file
    from markdown_utils import to_utf16_len, count_chars_until
    assert to_utf16_len("💗a") == 3
    assert count_chars_until("1 23:", ":", 2) == 2
    assert Strings.pluralization_string(23, ["пост", "поста", "постов"]) == "23 поста"
    assert callable(load_data_file) and LazyDict(a=1).a == 1


def test_client_markdown_settings_and_hook_utils():
    cu = importlib.import_module("client_utils")
    assert cu.account_scope is cu.hook_scope

    mu = importlib.import_module("markdown_utils")
    assert mu.ParsedMessage is mu.ParsedText
    parsed = mu.parse_markdown("**bold**")
    assert parsed.text == "bold"
    assert isinstance(parsed.entities[0].type, mu.TLEntityType)

    ps = importlib.import_module("plugin_settings")
    ps.invalidate("p1")
    ps.set_all_settings("p1", {"k": 123})
    assert ps.get_all_settings("p1")["k"] == 123
    ps.clear_settings("p1")
    assert ps.get_all_settings("p1") == {}

    hu = importlib.import_module("hook_utils")
    assert callable(hu.java_class)
    assert callable(hu.get_method)
    assert callable(hu.get_constructor)
