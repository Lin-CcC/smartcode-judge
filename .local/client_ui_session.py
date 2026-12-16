# -*- coding: utf-8 -*-
"""为客户端 UI E2E 重建一个未来开考的场次（关闭旧场次 → 新场次 → 分座/发布/密码/签到）。

用法：python .local/client_ui_session.py [提前秒数，默认 150]
"""
import json
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://127.0.0.1:18080"
CID = "e5cd7e4891bf95d1d19206ce24a7b32e"
META = json.load(open(".local/tokens.json", encoding="utf-8"))
T = META["tokens"]
fx_path = ".local/client_ui_fixture.json"
fx = json.load(open(fx_path, encoding="utf-8"))


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CID)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        try:
            return json.loads(raw)
        except Exception:
            return {"code": e.code, "raw": raw[:300]}


def need(name, r, cond=None):
    ok = r.get("code") == 200 and (cond is None or cond(r))
    print(("[PASS] " if ok else "[FAIL] ") + name + " :: " + json.dumps(r, ensure_ascii=False)[:200])
    if not ok:
        raise SystemExit(1)
    return r.get("data")


def main():
    lead = int(sys.argv[1]) if len(sys.argv) > 1 else 150
    activity_id = fx["activityId"]
    for s in call("GET", "/scj/exam/sessions?activityId=%s" % activity_id, token=T["teacher"])["data"]:
        if s["status"] != "closed":
            call("POST", "/scj/exam/session/%s/close" % s["id"], {}, T["teacher"])
            print("closed old session", s["id"])

    start = datetime.now() + timedelta(seconds=lead)
    end = datetime.now() + timedelta(hours=2)
    s = need("create session", call("POST", "/scj/exam/session", {
        "activityId": activity_id, "roomId": fx["roomId"],
        "startAt": start.strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": end.strftime("%Y-%m-%d %H:%M:%S"), "durationMin": 110}, T["teacher"]))
    need("assign seats", call("POST", "/scj/exam/session/%s/assign-seats" % s["id"], token=T["teacher"]))
    need("publish", call("POST", "/scj/exam/session/%s/publish" % s["id"], token=T["teacher"]))
    need("client required", call("POST", "/scj/exam/session/%s/client-required" % s["id"], {"required": True}, T["teacher"]))
    codes = need("entry codes", call("POST", "/scj/exam/session/%s/entry-codes" % s["id"], {}, T["teacher"]))
    code = next(c["code"] for c in codes["codes"] if str(c["userId"]) == str(META["users"]["student"]))
    need("student check-in", call("POST", "/scj/exam/checkin", {"sessionId": s["id"]}, T["student"]))

    fx.update({
        "sessionId": s["id"], "password": code,
        "startAt": int(start.timestamp() * 1000), "endAt": int(end.timestamp() * 1000)
    })
    json.dump(fx, open(fx_path, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    print("FIXTURE:", json.dumps(fx, ensure_ascii=False))


if __name__ == "__main__":
    main()
