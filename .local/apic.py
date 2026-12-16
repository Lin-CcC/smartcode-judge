import json, sys, urllib.request, urllib.error
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
_d = json.load(open(".local/tokens.json", encoding="utf-8"))
TOK = _d["tokens"]


def call(path, role="teacher", method="GET", body=None):
    req = urllib.request.Request(
        "http://127.0.0.1:18080" + path, method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Authorization": "Bearer " + TOK[role],
                 "Content-Type": "application/json",
                 "clientid": "e5cd7e4891bf95d1d19206ce24a7b32e"})
    try:
        with urllib.request.urlopen(req) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        return {"http": e.code, "body": e.read().decode()[:400]}


def j(o, n=1200):
    return json.dumps(o, ensure_ascii=False)[:n]
