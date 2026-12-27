"""Diagnostic locations for plugins. Never used to authorize an operation."""
import os
import sys


def get_plugin_id(fn=None):
    code = getattr(fn, "__code__", None)
    if code is None:
        try:
            frame = sys._getframe(2)
            code, line = frame.f_code, frame.f_lineno
            del frame
        except ValueError:
            return "", None
    else:
        line = code.co_firstlineno
    path = code.co_filename.replace("\\", "/").split("/")
    name = path[-1]
    owner = os.path.splitext(name)[0]
    for folder in ("ElyxPlugins", ".elyx_extracted"):
        if folder in path and path.index(folder) + 1 < len(path):
            owner = path[path.index(folder) + 1]
            break
    return f"[{name}:{code.co_name}:{line}] ", owner
