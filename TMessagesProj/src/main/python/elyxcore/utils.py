"""Public Elyx utilities, backed by the normal SDK services."""
from elyx_runtime.facade import gen, gen2, mvel_execute
from elyx_runtime.utils import LazyDict


def safe_func(fn):
    from android_utils import safe_call
    from extera_utils.lifecycle import bind
    callback = bind(fn)
    return lambda *args, **kwargs: safe_call(callback, *args, **kwargs)


def safe_run_on_queue(fn):
    from client_utils import run_on_queue
    return run_on_queue(safe_func(fn))


def hash_map(dict_):
    from java.util import HashMap
    result = HashMap()
    for key, value in dict_.items():
        result.put(key, value)
    return result


def resize_image(image: bytes, width: int, height: int) -> bytes:
    from io import BytesIO
    from PIL import Image
    if width < 1 or height < 1 or width * height > 16 * 1024 * 1024:
        raise ValueError("invalid output image dimensions")
    with Image.open(BytesIO(image)) as source, BytesIO() as output:
        with source.resize((width, height)) as resized:
            resized.save(output, format="PNG")
        return output.getvalue()
