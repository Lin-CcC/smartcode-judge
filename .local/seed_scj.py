# -*- coding: utf-8 -*-
"""Seed SCJ roles/menus/users through the RuoYi admin API (idempotent-ish)."""
import json
import sys
import urllib.request

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"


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


def ensure_menu(token, parent_id, name, order, path, menu_type, perms="", icon="", component=None):
    # find existing by name under parent
    r = call("GET", "/system/menu/list?menuName=" + urllib.parse.quote(name), token=token)
    for m in r.get("data") or []:
        if m.get("menuName") == name and str(m.get("parentId", -1)) == str(parent_id):
            return m["menuId"]
    body = {
        "parentId": parent_id, "menuName": name, "orderNum": order, "path": path,
        "menuType": menu_type, "perms": perms, "icon": icon, "visible": "0",
        "status": "0", "isFrame": "1", "isCache": "0",
    }
    if menu_type == "C":
        body["component"] = component or ("scj/" + path + "/index")
    r = call("POST", "/system/menu", body, token)
    if r.get("code") != 200:
        raise SystemExit("create menu failed: %s" % r)
    r = call("GET", "/system/menu/list?menuName=" + urllib.parse.quote(name), token=token)
    for m in r.get("data") or []:
        if m.get("menuName") == name and str(m.get("parentId", -1)) == str(parent_id):
            return m["menuId"]
    raise SystemExit("menu not found after create: " + name)


def ensure_role(token, name, key, menu_ids):
    r = call("GET", "/system/role/list?roleKey=" + urllib.parse.quote(key), token=token)
    for row in r.get("rows") or []:
        if row.get("roleKey") == key:
            other = call("GET", "/system/role/" + str(row["roleId"]), token=token)
            d = other.get("data") or {}
            existing = list(d.get("menuIds") or [])
            merged = sorted({str(x) for x in existing} | {str(x) for x in menu_ids})
            body = {
                "roleId": row["roleId"], "roleName": d.get("roleName") or name,
                "roleKey": key, "roleSort": d.get("roleSort") or 5,
                "status": d.get("status") or "0", "dataScope": d.get("dataScope") or "1",
                "menuCheckStrictly": True, "deptCheckStrictly": True,
                "menuIds": merged, "deptIds": [], "remark": d.get("remark") or "",
            }
            call("PUT", "/system/role", body, token)
            return row["roleId"]
    body = {
        "roleName": name, "roleKey": key, "roleSort": 5, "status": "0",
        "dataScope": "1", "menuCheckStrictly": True, "deptCheckStrictly": True,
        "menuIds": menu_ids, "deptIds": [], "remark": "SCJ seeded role",
    }
    r = call("POST", "/system/role", body, token)
    if r.get("code") != 200:
        raise SystemExit("create role failed: %s" % r)
    r = call("GET", "/system/role/list?roleKey=" + urllib.parse.quote(key), token=token)
    for row in r.get("rows") or []:
        if row.get("roleKey") == key:
            return row["roleId"]
    raise SystemExit("role not found after create: " + key)


def ensure_user(token, username, nickname, password, role_id):
    r = call("GET", "/system/user/list?userName=" + urllib.parse.quote(username), token=token)
    for row in r.get("rows") or []:
        if row.get("userName") == username:
            return row["userId"]
    body = {
        "userName": username, "nickName": nickname, "password": password,
        "deptId": 103, "status": "0", "sex": "0", "roleIds": [role_id],
        "postIds": [], "remark": "SCJ seeded user",
    }
    r = call("POST", "/system/user", body, token)
    if r.get("code") != 200:
        raise SystemExit("create user failed: %s" % r)
    r = call("GET", "/system/user/list?userName=" + urllib.parse.quote(username), token=token)
    for row in r.get("rows") or []:
        if row.get("userName") == username:
            return row["userId"]
    raise SystemExit("user not found after create: " + username)


def main():
    admin = login("admin", "admin123")
    root = ensure_menu(admin, 0, "SCJ教学", 10, "scj", "M", icon="education")
    menus = {}
    for name, path, perm in [
        ("课程管理", "course", "scj:course:edit"),
        ("题库管理", "problem", "scj:problem:edit"),
        ("作业考试", "activity", "scj:activity:edit"),
        ("成绩管理", "grade", "scj:grade:publish"),
    ]:
        menus[perm] = ensure_menu(admin, root, name, 1, path, "C", perms=perm)
    menus["scj:activity:list"] = ensure_menu(
        admin, menus["scj:activity:edit"], "活动查询", 1, "activityList", "F", perms="scj:activity:list")
    stat_menus = [
        ensure_menu(admin, root, "活动概览", 5, "activity-overview", "C",
                    perms="scj:activity:list", component="scj/stats/overview/index"),
        ensure_menu(admin, root, "排名", 6, "ranking", "C",
                    perms="scj:activity:list", component="scj/stats/ranking/index"),
        ensure_menu(admin, root, "提交记录", 7, "submission", "C",
                    perms="scj:activity:list", component="scj/submission/index"),
        ensure_menu(admin, root, "试卷分析", 8, "paper-analysis", "C",
                    perms="scj:activity:list", component="scj/stats/paper/index"),
        ensure_menu(admin, root, "主观题评阅", 9, "review", "C",
                    perms="scj:grade:publish", component="scj/review/index"),
        ensure_menu(admin, root, "考试安排", 10, "exam", "C",
                    perms="scj:activity:list", component="scj/exam/index"),
        ensure_menu(admin, root, "监考台", 11, "proctor", "C",
                    perms="scj:activity:list", component="scj/proctor/index"),
    ]
    student_menus = [
        ensure_menu(admin, root, "我的班级", 2, "my-course", "C", component="scj/student/course/index"),
        ensure_menu(admin, root, "我的练习", 3, "my-activity", "C", component="scj/student/activity/index"),
        ensure_menu(admin, root, "我的成绩", 4, "my-grade", "C", component="scj/student/grade/index"),
        ensure_menu(admin, root, "我的提交", 5, "my-submission", "C", component="scj/student/submission/index"),
    ]
    teacher_role = ensure_role(admin, "SCJ教师", "scj_teacher",
                               [root] + list(menus.values()) + stat_menus)
    student_role = ensure_role(admin, "SCJ学生", "scj_student", [root] + student_menus)
    teacher_id = ensure_user(admin, "teacher1", "教师一", "Teacher@123", teacher_role)
    student_id = ensure_user(admin, "student1", "学生一", "Student@123", student_role)
    outsider_id = ensure_user(admin, "student2", "学生二", "Student@123", student_role)
    tokens = {"admin": admin,
              "teacher": login("teacher1", "Teacher@123"),
              "student": login("student1", "Student@123"),
              "outsider": login("student2", "Student@123")}
    out = {"menus": menus, "rootMenu": root,
           "roles": {"teacher": teacher_role, "student": student_role},
           "users": {"teacher": teacher_id, "student": student_id, "outsider": outsider_id},
           "tokens": tokens}
    with open(".local/tokens.json", "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=2)
    print(json.dumps({k: v for k, v in out.items() if k != "tokens"}, ensure_ascii=False))


if __name__ == "__main__":
    import urllib.parse
    main()
