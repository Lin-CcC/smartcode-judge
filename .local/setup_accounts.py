# -*- coding: utf-8 -*-
"""建立三端测试账号：平台超管 / 院系管理员 / 教师(2 名) / 学生(2 名)。

幂等：已存在则复用。账号与角色一律走接口创建，顺带验证管理员侧的建角色、建账号链路。
"""
import json
import sys
import urllib.error
import urllib.request

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
DEPT = 103

ACCOUNTS = {
    "admin": ("admin", "admin123"),
    "teacher": ("teacher1", "Teacher@123"),
    "teacher2": ("teacher2", "Teacher@123"),
    "student": ("student1", "Student@123"),
    "outsider": ("student2", "Student@123"),
    "orgadmin": ("orgadmin01", "OrgAdmin@123"),
}


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        try:
            return json.loads(raw)
        except Exception:
            return {"http": e.code, "raw": raw[:300]}


def login(username, password):
    r = call("POST", "/auth/login", {
        "clientId": CLIENT, "grantType": "password", "tenantId": "000000",
        "username": username, "password": password})
    if r.get("code") != 200:
        raise SystemExit("login failed for %s: %s" % (username, r))
    return r["data"]["access_token"]


def find_role(admin, role_key):
    r = call("GET", "/system/role/list?pageSize=200&roleKey=" + role_key, token=admin)
    for row in r.get("rows") or []:
        if row.get("roleKey") == role_key:
            return row["roleId"]
    return None


def find_user(admin, username):
    r = call("GET", "/system/user/list?pageSize=300&userName=" + username, token=admin)
    for row in r.get("rows") or []:
        if row.get("userName") == username:
            return row["userId"]
    return None


def main():
    admin = login(*ACCOUNTS["admin"])

    # 1. 角色：scj_teacher / scj_student 已由 seed 建好，这里补 scj_org_admin
    roles = {}
    for key in ("scj_teacher", "scj_student", "scj_org_admin"):
        rid = find_role(admin, key)
        if rid is None and key == "scj_org_admin":
            r = call("POST", "/system/role", {
                "roleName": "院系管理员", "roleKey": key, "roleSort": 4,
                "dataScope": "5", "status": "0", "menuIds": [], "deptIds": []}, admin)
            print("[role] 创建 %s -> code=%s msg=%s" % (key, r.get("code"), r.get("msg")))
            rid = find_role(admin, key)
        roles[key] = rid
        print("[role] %-16s = %s" % (key, rid))
    if not roles["scj_org_admin"]:
        raise SystemExit("院系管理员角色创建失败，后续无法测试管理端")

    # 2. 账号（用户名 → 角色 / 昵称 / 口令，显式配对，不靠 ACCOUNTS 反查）
    wanted = {
        "teacher2": ("scj_teacher", "教师二", "Teacher@123"),
        "orgadmin01": ("scj_org_admin", "院系管理员一", "OrgAdmin@123"),
    }
    for username, (role_key, nickname, password) in wanted.items():
        if find_user(admin, username):
            print("[user] %s 已存在，跳过" % username)
            continue
        r = call("POST", "/system/user", {
            "userName": username, "nickName": nickname, "password": password,
            "roleIds": [roles[role_key]], "deptId": DEPT}, admin)
        print("[user] 创建 %s -> code=%s msg=%s" % (username, r.get("code"), r.get("msg")))

    # 3. 令牌入库
    store = json.load(open(".local/tokens.json", encoding="utf-8"))
    tokens = store.setdefault("tokens", {})
    users = store.setdefault("users", {})
    for key, (username, pwd) in ACCOUNTS.items():
        tokens[key] = login(username, pwd)
        info = call("GET", "/system/user/getInfo", token=tokens[key]).get("data") or {}
        users[key] = (info.get("user") or {}).get("userId")
        store.setdefault("role_keys", {})[key] = info.get("roles") or []
        print("[token] %-9s %-11s roles=%s" % (key, username, info.get("roles")))
    with open(".local/tokens.json", "w", encoding="utf-8") as f:
        json.dump(store, f, ensure_ascii=False, indent=2)
    print("\n[ok] 三端账号就绪，令牌已写入 .local/tokens.json")


if __name__ == "__main__":
    main()
