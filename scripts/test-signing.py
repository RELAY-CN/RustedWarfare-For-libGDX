"""仅使用虚构凭证验证子进程隔离、失败传播和密钥销毁。"""
import contextlib
import importlib.util
import io
from pathlib import Path
import sys
import tempfile

spec = importlib.util.spec_from_file_location("signing", Path(__file__).with_name("prepare-signing.py"))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
with tempfile.TemporaryDirectory() as directory:
    data = dict(KEYSTORE_BASE64="dGVzdA==", KEYSTORE_PASSWORD="store", KEY_ALIAS="alias", KEY_PASSWORD="key")
    for code in (0, 7):
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            result = module.run_signed(data, directory, [sys.executable, "-c", """
import os, pathlib, stat, sys
key = pathlib.Path(os.environ['RW_SIGNING_KEYSTORE'])
assert key.read_bytes() == b'test'
assert os.environ['RW_SIGNING_ALIAS'] == 'alias'
assert os.environ['RW_SIGNING_STORE_PASSWORD'] == 'store'
assert os.environ['RW_SIGNING_KEY_PASSWORD'] == 'key'
assert 'SIGNING_JSON' not in os.environ
if os.name != 'nt': assert stat.S_IMODE(key.stat().st_mode) == 0o600
sys.exit(int(sys.argv[1]))
""", str(code)])
        assert code == result
        assert [] == list(Path(directory).iterdir())
        assert 4 == output.getvalue().count("::add-mask::")
    for bad in ({}, dict(data, KEY_ALIAS="a\ninjected=value"), dict(data, KEYSTORE_BASE64="%%%")):
        try:
            module.run_signed(bad, directory, [sys.executable, "-c", "pass"])
        except ValueError:
            pass
        else:
            raise AssertionError("Malformed signing input accepted")
    try:
        with contextlib.redirect_stdout(io.StringIO()):
            module.run_signed(data, directory, [str(Path(directory) / "missing-command")])
    except FileNotFoundError:
        pass
    assert [] == list(Path(directory).iterdir())
print("Signing isolation, failure propagation and cleanup checks passed")
