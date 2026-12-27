"""Cancellable SDK callbacks scoped to one load of a plugin."""
import threading
import weakref


class PluginScope:
    def __init__(self, plugin_id):
        self.plugin_id = plugin_id
        self.stop_event = threading.Event()
        self._callbacks = weakref.WeakSet()
        self._cleanup = []
        self._guard = threading.Lock()

    def register_cleanup(self, cleanup):
        with self._guard:
            if not self.stop_event.is_set():
                self._cleanup.append(cleanup)
                return
        cleanup()

    def close(self):
        with self._guard:
            if self.stop_event.is_set():
                return
            self.stop_event.set()
            tasks = list(self._callbacks)
            cleanup, self._cleanup = self._cleanup, []
        # A cancellation may itself post UI work. Never call out under a lock.
        for task in tasks:
            task.cancel()
        for fn in reversed(cleanup):
            from android_utils import safe_call
            safe_call(fn)


def capture_scope(fn=None):
    import sys
    loader = sys.modules.get("extera_utils.plugin_loader")
    lookup = getattr(loader, "_callback_scope", None)
    return lookup(fn) if lookup is not None else None


class ManagedCallback:
    """A pending handler releases its Python closure as soon as the plugin stops."""
    def __init__(self, fn, scope=None, once=False):
        self.scope = scope
        self._fn = fn
        self._once = once
        self._cancel = None
        self._cancelled = False
        self._guard = threading.Lock()
        if scope is not None:
            with scope._guard:
                if scope.stop_event.is_set():
                    self._fn = None
                    self._cancelled = True
                else:
                    scope._callbacks.add(self)

    @property
    def cancelled(self):
        return self._cancelled or (self.scope is not None and self.scope.stop_event.is_set())

    def set_cancel(self, cancel):
        with self._guard:
            if not self._cancelled:
                if self._fn is not None:
                    self._cancel = cancel
                return
        from android_utils import safe_call
        safe_call(cancel)

    def cancel(self):
        with self._guard:
            self._cancelled = True
            self._fn = None
            cancel, self._cancel = self._cancel, None
        if cancel is not None:
            from android_utils import safe_call
            safe_call(cancel)

    def __call__(self, *args, **kwargs):
        with self._guard:
            fn = self._fn
            if fn is None or self.cancelled:
                return None
            if self._once:
                self._fn = self._cancel = None
        # Resolve the original function at execution time. A scope supplied by
        # a plugin never grants the identity or permissions of another plugin.
        from android_utils import _plugin_mark
        with _plugin_mark(fn):
            return fn(*args, **kwargs)


def bind_task(fn, *, once=False, scope=None):
    return ManagedCallback(fn, scope if scope is not None else capture_scope(fn), once)


def _scheduled(fn):
    """Only loaded plugins have a generation that can be cancelled."""
    scope = capture_scope(fn)
    return fn if scope is None else ManagedCallback(fn, scope, once=True)


def bind(fn, *, once=False):
    return bind_task(fn, once=once)


def bind_request(fn):
    return bind_task(fn, once=True)
