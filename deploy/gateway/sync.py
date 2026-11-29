"""SSH 게이트웨이(sshpiper workingdir 플러그인)의 설정 폴더를 백엔드의 접속 경로로 다시 만든다.

몇 초마다 GET /internal/gateway/routes를 받아, 실행 중인 인스턴스의 접속 이름마다 폴더 하나를 둔다.

    <ROUTES_DIR>/<접속 이름>/sshpiper_upstream   tfx@127.0.0.1:<터널 포트>
    <ROUTES_DIR>/<접속 이름>/authorized_keys     소유자가 등록한 공개 키(게이트웨이가 사용자를 확인한다)
    <ROUTES_DIR>/<접속 이름>/id_rsa              게이트웨이의 키(인스턴스에 접속할 때 쓴다. 형식은 ed25519)

목록에 없는 폴더는 지운다(종료한 인스턴스로는 들어갈 수 없게). 백엔드가 응답하지 않으면 지금 폴더를 그대로 둔다.
파일은 sshpiper의 권한 검사(그룹과 다른 사용자에게 권한이 없어야 함)에 맞춰 0400으로 쓴다.
"""

import json
import os
import re
import shutil
import sys
import tempfile
import time
import urllib.error
import urllib.request

BACKEND = os.environ.get("BACKEND_URL", "http://127.0.0.1:8080").rstrip("/")
TOKEN = os.environ["GATEWAY_API_TOKEN"]
ROOT = os.environ.get("ROUTES_DIR", "/var/sshpiper")
UPSTREAM_USER = os.environ.get("UPSTREAM_USER", "tfx")
KEY_FILE = os.environ.get("GATEWAY_KEY", "/secrets/gateway_ed25519")
INTERVAL = float(os.environ.get("INTERVAL_SECONDS", "3"))

# 접속 이름은 학번 또는 학번-이름(영소문자, 숫자, -)이다. 경로로 쓰므로 그 밖의 문자는 받지 않는다
NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9-]{0,44}$")
KEY_LINE = re.compile(r"^[A-Za-z0-9@.-]+ [A-Za-z0-9+/=]+( [^\r\n]*)?$")


def fetch():
    req = urllib.request.Request(BACKEND + "/internal/gateway/routes",
                                 headers={"Authorization": "Bearer " + TOKEN, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=10) as resp:
        return json.load(resp)["routes"]


def write(path, data):
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(path), prefix=".tmp-")
    with os.fdopen(fd, "w") as f:
        f.write(data)
    os.chmod(tmp, 0o400)
    os.replace(tmp, path)


def apply(routes, private_key):
    wanted = {}
    for r in routes:
        name, port = r.get("sshUsername", ""), r.get("tunnelPort")
        if not NAME.match(name) or not isinstance(port, int) or not 1024 <= port <= 65535:
            print("skip invalid route", repr(name), port, file=sys.stderr)
            continue
        keys = [k.strip() for k in r.get("authorizedKeys", []) if KEY_LINE.match(k.strip())]
        wanted[name] = (port, keys)

    for name, (port, keys) in wanted.items():
        d = os.path.join(ROOT, name)
        os.makedirs(d, mode=0o700, exist_ok=True)
        files = {
            "sshpiper_upstream": f"{UPSTREAM_USER}@127.0.0.1:{port}\n",
            "authorized_keys": "".join(k + "\n" for k in keys),
            "id_rsa": private_key,
        }
        for fname, content in files.items():
            p = os.path.join(d, fname)
            try:
                with open(p) as f:
                    if f.read() == content:
                        continue
            except FileNotFoundError:
                pass
            write(p, content)

    for name in os.listdir(ROOT):
        if name not in wanted and not name.startswith("."):
            shutil.rmtree(os.path.join(ROOT, name), ignore_errors=True)
    return len(wanted)


def main():
    os.makedirs(ROOT, mode=0o700, exist_ok=True)
    with open(KEY_FILE) as f:
        private_key = f.read()
    last = None
    while True:
        try:
            n = apply(fetch(), private_key)
            if n != last:
                print(f"routes: {n}")
                last = n
        except (urllib.error.URLError, OSError, ValueError, KeyError) as e:
            print("sync failed (keeping current routes):", e, file=sys.stderr)
        time.sleep(INTERVAL)


if __name__ == "__main__":
    main()
