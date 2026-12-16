# -*- coding: utf-8 -*-
"""Refresh access tokens for admin/teacher/student and merge them into .local/tokens.json."""
import json
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
ACCOUNTS = {
    "admin": ("admin", "admin123"),
    "teacher": ("teacher1", "Teacher@123"),
    "teacher2": ("teacher2", "Teacher@123"),
    "orgadmin": ("orgadmin01", "OrgAdmin@123"),
    "student": ("student1", "Student@123"),
    "outsider": ("student2", "Student@123"),
}


def call(method, path, body=None, token=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        return json.loads(e.read().decode())


def login(username, password):
    r = call("POST", "/auth/login", {
        "clientId": CLIENT, "grantType": "password", "tenantId": "000000",
        "username": username, "password": password})
    if r.get("code") != 200:
        raise SystemExit("login failed for %s: %s" % (username, r))
    return r["data"]["access_token"]


with open(".local/tokens.json", encoding="utf-8") as f:
    store = json.load(f)
tokens = store.setdefault("tokens", {})
for key, (user, pwd) in ACCOUNTS.items():
    tokens[key] = login(user, pwd)
    print("%s token refreshed" % key)
with open(".local/tokens.json", "w", encoding="utf-8") as f:
    json.dump(store, f, ensure_ascii=False, indent=2)
