import os
import sys

import pytest

sys.dont_write_bytecode = True


@pytest.fixture
def directory_links(monkeypatch):
    """Use a real NTFS junction when Windows denies unprivileged symlinks."""
    if os.name != "nt":
        return
    import _winapi
    symlink = os.symlink

    def link(src, dst, *args, **kwargs):
        try:
            symlink(src, dst, *args, **kwargs)
        except OSError as exc:
            if exc.winerror != 1314 or not os.path.isdir(src):
                raise
            _winapi.CreateJunction(os.fspath(src), os.fspath(dst))

    monkeypatch.setattr(os, "symlink", link)
