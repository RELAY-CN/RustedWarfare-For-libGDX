"""仅在指定构建子进程中提供正式签名凭证，退出后销毁临时密钥。"""
import base64
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile


def run_signed(data, directory, command):
    fields = ("KEYSTORE_BASE64", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    if not command or not all(isinstance(data.get(key), str) and data[key] and "\n" not in data[key]
               and "\r" not in data[key] for key in fields):
        raise ValueError("Signing JSON requires four nonempty single-line fields")
    key_bytes = base64.b64decode(data["KEYSTORE_BASE64"], validate=True)
    if not key_bytes:
        raise ValueError("Signing keystore must not be empty")
    for field in fields:
        print("::add-mask::" + data[field].replace("%", "%25"), flush=True)
    environment = os.environ.copy()
    environment.pop("SIGNING_JSON", None)
    # 临时目录隔离并发构建，mkstemp 从创建起即限制为当前用户可读写。
    with tempfile.TemporaryDirectory(prefix="rw-signing-", dir=directory) as temporary:
        descriptor, key_path = tempfile.mkstemp(suffix=".keystore", dir=temporary)
        with os.fdopen(descriptor, "wb") as key:
            key.write(key_bytes)
        Path(key_path).chmod(0o600)
        environment.update(RW_SIGNING_KEYSTORE=key_path, RW_SIGNING_ALIAS=data["KEY_ALIAS"],
                           RW_SIGNING_STORE_PASSWORD=data["KEYSTORE_PASSWORD"],
                           RW_SIGNING_KEY_PASSWORD=data["KEY_PASSWORD"])
        return subprocess.run(command, env=environment, check=False).returncode


if __name__ == "__main__":
    command = sys.argv[1:]
    if command[:1] == ["--"]:
        command = command[1:]
    sys.exit(run_signed(json.loads(os.environ["SIGNING_JSON"]), os.environ.get("RUNNER_TEMP"), command))
