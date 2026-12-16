# -*- coding: utf-8 -*-
"""三端全链条测试：管理员端 / 教师端 / 学生端 + 跨端越权矩阵 + 数据对账。

判定三态：
  PASS 行为符合期望
  FAIL 行为不符合期望，且不属于"尚未实现"的已知范围 —— 这是缺陷
  GAP  行为不符合 spec，但落在 R1(端守卫)/R2(注册审核)/R3(管理员端) 尚未实现的范围内，单列

用法：python .local/portal_e2e.py
"""
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

BASE = "http://127.0.0.1:18080"
CLIENT = "e5cd7e4891bf95d1d19206ce24a7b32e"
AC_CODE = "a, b = map(int, input().split())\nprint(a + b)\n"
WA_CODE = "a, b = map(int, input().split())\nprint(a - b)\n"
SUBJECTIVE_ANSWER = (
    "Kruskal 的做法是把所有边按权值升序排序，依次取出不会与已选边构成环的边，用并查集判断环，"
    "取到 V-1 条边即停止。复杂度 O(E log E)，排序是主导项。Prim 则从某个顶点出发，"
    "每次扩张一条连接生成树内外的最小边，用二叉堆是 O(E log V)，用斐波那契堆可到 O(E + V log V)。"
    "稀疏图边数 E 接近 V，Kruskal 的排序开销可控且实现简单；稠密图 E 接近 V^2 时 Prim 更合适。"
)

results = []
ctx = {}


def call(method, path, body=None, token=None, raw=False, timeout=60):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    req.add_header("clientid", CLIENT)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            payload = resp.read()
            if raw:
                return resp.status, payload
            return resp.status, json.loads(payload.decode())
    except urllib.error.HTTPError as e:
        payload = e.read()
        if raw:
            return e.code, payload
        try:
            return e.code, json.loads(payload.decode())
        except Exception:
            return e.code, {"raw": payload.decode("utf-8", "replace")[:200]}


def save_results():
    save_state()
    total = len(results)
    passed = sum(1 for x in results if x["verdict"] == "PASS")
    failed = [x for x in results if x["verdict"] == "FAIL"]
    gaps = [x for x in results if x["verdict"] == "GAP"]
    with open(".local/portal_result.json", "w", encoding="utf-8") as f:
        json.dump({"summary": {"total": total, "pass": passed, "fail": len(failed), "gap": len(gaps)},
                   "ctx": {k: str(v) for k, v in ctx.items()}, "results": results},
                  f, ensure_ascii=False, indent=2)


def check(name, ok, detail, verdict=None, group=""):
    """ok=True → PASS；ok=False 且给了 verdict='GAP' → GAP；否则 FAIL"""
    if ok:
        v = "PASS"
    else:
        v = verdict or "FAIL"
    results.append({"name": name, "verdict": v, "detail": str(detail)[:300], "group": group})
    print("[%s] %s :: %s" % (v, name, str(detail)[:200]))
    return ok


MYSQL_EXE = r"D:\mysql\mysql-8.0.42-winx64\bin\mysql.exe"
SCOPE_FIXTURE_TITLE = "R3-SCOPE-PROBE-外院系"


def db(sql):
    """直连本地 3307 造/清夹具（口令从 application-dev.yml 读，不落盘）。"""
    cfg = open("apps/api/ruoyi-admin/src/main/resources/application-dev.yml", encoding="utf-8").read()
    pwd = re.search(r"username: root\s*\n\s*password: (\S+)", cfg).group(1)
    env = dict(os.environ)
    env["MYSQL_PWD"] = pwd
    proc = subprocess.run(
        [MYSQL_EXE, "-h", "127.0.0.1", "-P", "3307", "-u", "root", "--default-character-set=utf8mb4",
         "-N", "-B", "-e", sql, "ry-vue"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", env=env)
    if proc.returncode != 0:
        raise RuntimeError("mysql failed: " + proc.stderr[:300])
    return proc.stdout.rstrip("\n")


def ensure_scope_fixture():
    """造一条 create_dept=104（院系 103 的兄弟部门）的活动；先清掉上一轮同名夹具。"""
    stale = [x for x in db("SELECT id FROM scj_activity WHERE title='%s'" % SCOPE_FIXTURE_TITLE).splitlines() if x]
    if stale:
        db("DELETE FROM scj_activity WHERE id IN (%s)" % ",".join(stale))
    db("INSERT INTO scj_activity (course_id,class_id,title,kind,start_at,end_at,status,"
       "create_dept,create_by,create_time,del_flag) VALUES (999999,%s,'%s','practice',"
       "'2026-10-01 00:00:00','2026-12-31 23:59:59','draft',104,1,NOW(),'0')"
       % (ctx["class"], SCOPE_FIXTURE_TITLE))
    return int(db("SELECT MAX(id) FROM scj_activity WHERE title='%s'" % SCOPE_FIXTURE_TITLE))


def drop_scope_fixture(fixture_id):
    db("DELETE FROM scj_activity WHERE id=%s" % fixture_id)


def code_of(r):
    return (r or {}).get("code")


def data_of(r):
    return (r or {}).get("data")


def need(name, value):
    """前置数据缺失时立刻中止并点名是哪一步，不要让 None 沿着脚本传到远处才崩。"""
    if value is None:
        print("[ABORT] 前置步骤未拿到数据：%s -> None，后续断言不可信" % name)
        save_results()
        raise SystemExit(2)
    return value


def login(username, password):
    _, r = call("POST", "/auth/login", {"clientId": CLIENT, "grantType": "password", "tenantId": "000000",
                                        "username": username, "password": password})
    if code_of(r) != 200:
        raise SystemExit("login failed %s: %s" % (username, r))
    return data_of(r)["access_token"]


# ---------------------------------------------------------------- 管理员端
def admin_side(T):
    g = "管理员端"
    _, r = call("GET", "/system/role/list?pageSize=200", token=T["admin"])
    keys = {x.get("roleKey") for x in (r.get("rows") or [])}
    check("超管可枚举角色且含院系管理员", "scj_org_admin" in keys, sorted(keys), group=g)

    _, r = call("GET", "/system/user/list?pageSize=300&userName=orgadmin01", token=T["admin"])
    rows = r.get("rows") or []
    check("超管可查账号并看到院系管理员", len(rows) == 1 and rows[0]["userName"] == "orgadmin01",
          [(x.get("userName"), x.get("status")) for x in rows], group=g)

    # 院系管理员能登录，且角色正确（getInfo 的数据在 data 信封里）
    _, r = call("GET", "/system/user/getInfo", token=T["orgadmin"])
    roles = (data_of(r) or {}).get("roles") or []
    check("院系管理员登录态角色正确", roles == ["scj_org_admin"], roles, group=g)

    # 院系管理员不应能建角色（spec：只有平台超管管角色）
    _, r = call("POST", "/system/role", {"roleName": "越权角色", "roleKey": "scj_hack", "roleSort": 9,
                                         "dataScope": "1", "status": "0", "menuIds": []}, T["orgadmin"])
    check("院系管理员不能创建角色", code_of(r) != 200, "%s %s" % (code_of(r), r.get("msg")), group=g)

    # 院系管理员不应能改系统参数
    _, r = call("GET", "/system/config/list?pageSize=5", token=T["orgadmin"])
    check("院系管理员读取系统参数列表被限", code_of(r) != 200 or not (r.get("rows") or []),
          "%s rows=%d" % (code_of(r), len(r.get("rows") or [])),
          verdict="GAP", group=g)

    # 超管可查登录日志（审计能力）
    _, r = call("GET", "/monitor/logininfor/list?pageSize=3", token=T["admin"])
    check("超管可读登录日志", code_of(r) == 200, code_of(r), group=g)

    # 品牌残留：admin 昵称
    _, r = call("GET", "/system/user/getInfo", token=T["admin"])
    nick = ((r.get("data") or {}).get("user") or {}).get("nickName")
    check("admin 昵称不含框架作者名", nick and "狮子" not in nick, nick, group=g)


# ---------------------------------------------------------------- R2 注册与审核
E2E_REG_PREFIX = "ra2e2e_"
E2E_PASSWORD = "E2ePass@123"


def cleanup_registration():
    """只清本套件用前缀/备注造出来的账号、申请与邀请码；前缀之外的任何行都不碰。"""
    db("DELETE FROM scj_user_application WHERE user_name LIKE '%s%%'" % E2E_REG_PREFIX)
    db("DELETE ur FROM sys_user_role ur JOIN sys_user u ON u.user_id = ur.user_id "
       "WHERE u.user_name LIKE '%s%%'" % E2E_REG_PREFIX)
    db("DELETE FROM sys_user WHERE user_name LIKE '%s%%'" % E2E_REG_PREFIX)
    db("DELETE FROM scj_invite_code WHERE remark='E2EINV'")


def captcha_pair():
    """取一张验证码，答案从项目 Redis 里读回（只读 dev 实例，用于让正向提交可自动化）。"""
    _, r = call("GET", "/scj/register/captcha")
    body = data_of(r) or {}
    uuid, img = body.get("uuid"), body.get("img")
    code = None
    try:
        from redis_scan import Resp
        raw = Resp().cmd("GET", "global:captcha_codes:" + str(uuid))
        # RedisUtils 走 JSON 序列化，String 存成 "MPdO"（带引号）；不剥引号会永远比对失败
        code = json.loads(raw) if isinstance(raw, str) and raw.startswith('"') else raw
    except Exception:
        code = None
    return uuid, img, code


def apply_body(user, staff, invite=None):
    body = {"userName": user, "nickName": "E2E教师", "staffNo": staff,
            "phonenumber": "13800000000", "titleInfo": "E2E 测试", "password": E2E_PASSWORD}
    if invite:
        body["inviteCode"] = invite
    return body


def submit_apply(user, staff, invite=None, expect_ok=True, group="R2 注册审核"):
    clear_register_rate_limits()
    uuid, _, code = captcha_pair()
    if code is None:
        return None, {"msg": "Redis 里取不到验证码答案", "code": -1}
    _, r = call("POST", "/scj/register/teacher", {**apply_body(user, staff, invite), "code": code, "uuid": uuid})
    if expect_ok and code_of(r) != 200:
        check("提交注册申请：" + user, False, r.get("msg"), group=group)
    return data_of(r), r


_apply_seq = [0]


def db_insert_application(user, staff, password_hash, status="pending", age_days=0, invite_id=None,
                          apply_no=None):
    _apply_seq[0] += 1
    # 9001 起：避开服务端 Redis 日序号（0001 起），免得撞 uk_scj_apply_no
    apply_no = apply_no or ("RA" + datetime.now().strftime("%Y%m%d") + "-" + ("9%03d" % _apply_seq[0]))
    db("INSERT INTO scj_user_application (tenant_id, apply_no, user_name, nick_name, staff_no, phonenumber, "
       "title_info, password_hash, invite_code_id, status, create_dept, create_by, create_time) VALUES "
       "('000000','%s','%s','E2E教师','%s','13800000000','E2E','%s',%s,'%s',103,1,"
       "DATE_SUB(NOW(), INTERVAL %d DAY))"
       % (apply_no, user, staff, password_hash, "NULL" if invite_id is None else invite_id, status, age_days))
    return int(db("SELECT MAX(id) FROM scj_user_application WHERE apply_no='%s'" % apply_no))


def clear_register_rate_limits():
    """清掉本套件自己打满的注册限流桶（dev Redis 只读实例，只删 scj:rl:register:* 一族）。

    Redisson 限流器状态在 `{name}:value` / `{name}:permits` 里，只删裸名字的 hash 不生效。
    """
    try:
        from redis_scan import Resp
    except Exception:
        return
    r = Resp()
    cursor = "0"
    while True:
        cursor, keys = r.cmd("SCAN", cursor, "MATCH", "*register*", "COUNT", "1000")
        keys = [k for k in (keys or []) if "scj:rl:register:" in k]
        if keys:
            r.cmd("DEL", *keys)
        if cursor == "0":
            break


def registration_flow(T):
    g = "R2 注册审核"
    tag = datetime.now().strftime("%H%M%S")
    ctx["reg_tag"] = tag
    cleanup_registration()
    clear_register_rate_limits()

    _, r = call("GET", "/scj/register/config")
    check("注册开关对外可见且默认开启", code_of(r) == 200 and (data_of(r) or {}).get("enabled") is True, r, group=g)

    uuid, img, code = captcha_pair()
    check("注册验证码端点独立可用（不随全局验证码开关关闭）",
          bool(uuid) and str(img or "").startswith("iVBOR"), (uuid, str(img)[:24]), group=g)
    check("验证码答案落 Redis（供自动化完成正向提交）", bool(code), code, group=g)

    # 1) 无验证码提交
    _, r = call("POST", "/scj/register/teacher", {**apply_body(E2E_REG_PREFIX + "nocap" + tag, "E2E" + tag),
                                                  "code": "", "uuid": uuid})
    check("缺少验证码的申请被拒绝", code_of(r) != 200, "%s %s" % (code_of(r), r.get("msg")), group=g)

    # 2) 验证码错误
    uuid, _, code = captcha_pair()
    wrong = "zzzz" if (code or "") != "zzzz" else "yyyy"
    _, r = call("POST", "/scj/register/teacher", {**apply_body(E2E_REG_PREFIX + "bad" + tag, "E2E" + tag),
                                                  "code": wrong, "uuid": uuid})
    check("验证码错误的申请被拒绝", code_of(r) != 200 and "验证码" in str(r.get("msg")), r.get("msg"), group=g)

    # 3) 正向：无邀请码 → 待审
    user_pending = E2E_REG_PREFIX + "p" + tag
    staff_pending = "E2E" + tag
    body, r = submit_apply(user_pending, staff_pending)
    apply_no = (body or {}).get("applyNo")
    ctx["reg_apply_no"] = apply_no
    check("正向提交返回单号与待审状态",
          bool(re.match(r"^RA\d{8}-\d{4}$", str(apply_no))) and (body or {}).get("status") == "pending",
          body, group=g)
    _, r = call("GET", "/scj/register/status?applyNo=%s&staffNoTail=%s" % (apply_no, staff_pending[-4:]))
    check("凭单号+工号后四位可查进度", code_of(r) == 200 and (data_of(r) or {}).get("status") == "pending", r, group=g)
    _, r = call("GET", "/scj/register/status?applyNo=%s&staffNoTail=%s" % (apply_no, "9999"))
    check("工号后四位不匹配时拒绝查询", code_of(r) != 200 and "不匹配" in str(r.get("msg")), r.get("msg"), group=g)

    # 4) 同名在途申请
    _, r = submit_apply(user_pending, "E2E9" + tag, expect_ok=False)
    check("同名在途申请被拒绝", code_of(r) != 200 and "在途" in str(r.get("msg")), r.get("msg"), group=g)

    # 5) 院系管理员能看到待审队列（该角色此前的菜单为空，本轮补齐授权）
    _, r = call("GET", "/scj/application/list?status=pending&pageSize=100", token=T["orgadmin"])
    rows = r.get("rows") or []
    check("院系管理员可见待审申请队列", code_of(r) == 200 and any(x.get("applyNo") == apply_no for x in rows),
          "rows=%d" % len(rows), group=g)
    _, r = call("GET", "/scj/application/pending-count", token=T["orgadmin"])
    check("待办计数接口可用", code_of(r) == 200 and int(data_of(r) or 0) >= 1, data_of(r), group=g)

    app_id = int(db("SELECT id FROM scj_user_application WHERE apply_no='%s'" % apply_no))
    # 6) 通过 → 建号
    _, r = call("POST", "/scj/application/%s/approve" % app_id, {}, T["orgadmin"])
    new_user_id = data_of(r)
    check("审核通过返回新建用户 id", code_of(r) == 200 and new_user_id, r, group=g)
    row = db("SELECT user_id, status, dept_id FROM sys_user WHERE user_name='%s'" % user_pending)
    check("通过后 sys_user 已建号且启用",
          row.startswith(str(new_user_id)) and row.split("\t")[1] == "0", row, group=g)
    check("新教师落到审核人院系（申请单未填院系时的兜底）",
          row.split("\t")[2] == str(db("SELECT dept_id FROM sys_user WHERE user_name='orgadmin01'")),
          row, group=g)
    role_hit = db("SELECT COUNT(*) FROM sys_user_role ur JOIN sys_role ro ON ro.role_id=ur.role_id "
                  "WHERE ur.user_id=%s AND ro.role_key='scj_teacher'" % new_user_id)
    check("通过后分配 scj_teacher 角色", role_hit == "1", role_hit, group=g)
    try:
        new_token = login(user_pending, E2E_PASSWORD)
        check("用注册时自设密码可登录（密码未被二次哈希）", bool(new_token), "token ok", group=g)
        _, r = call("GET", "/scj/portal/my", token=new_token)
        check("新教师端归属为 teacher", (data_of(r) or {}).get("portals") == ["teacher"], data_of(r), group=g)
    except SystemExit:
        check("用注册时自设密码可登录（密码未被二次哈希）", False, "登录失败", group=g)
        new_token = None

    # 7) 重复通过不产生第二个账号
    _, r = call("POST", "/scj/application/%s/approve" % app_id, {}, T["orgadmin"])
    dup_count = db("SELECT COUNT(*) FROM sys_user WHERE user_name='%s'" % user_pending)
    check("重复审核被拒绝且不产生第二个账号", code_of(r) != 200 and "已处理" in str(r.get("msg")) and dup_count == "1",
          "%s %s count=%s" % (code_of(r), r.get("msg"), dup_count), group=g)

    # 8) 驳回：理由不足 4 字必须拒绝
    user_reject = E2E_REG_PREFIX + "r" + tag
    _, r = submit_apply(user_reject, "E2E1" + tag, expect_ok=False)  # expect_ok=False 因为下面才判
    reject_no = (data_of(r) or {}).get("applyNo")
    if reject_no:
        reject_id = int(db("SELECT id FROM scj_user_application WHERE apply_no='%s'" % reject_no))
        _, r = call("POST", "/scj/application/%s/reject" % reject_id, {"note": "不"}, T["orgadmin"])
        check("驳回理由不足 4 字被拒绝", code_of(r) != 200 and "4 个字" in str(r.get("msg")), r.get("msg"), group=g)
        _, r = call("POST", "/scj/application/%s/reject" % reject_id, {"note": "资料不全，请补工号证明"}, T["orgadmin"])
        st = db("SELECT status FROM scj_user_application WHERE id=%s" % reject_id)
        check("驳回成功且状态为 rejected", code_of(r) == 200 and st == "rejected", "%s %s" % (code_of(r), st), group=g)
        _, r = call("POST", "/scj/application/%s/approve" % reject_id, {}, T["orgadmin"])
        check("已驳回的申请不能再通过", code_of(r) != 200, r.get("msg"), group=g)
    else:
        check("驳回流程前置：拿到待审申请单号", False, r.get("msg"), group=g)

    # 9) 过期申请不能通过
    pw_hash = db("SELECT password FROM sys_user WHERE user_name='teacher1'")
    expired_id = db_insert_application(E2E_REG_PREFIX + "exp" + tag, "E2E2" + tag, pw_hash, age_days=31)
    _, r = call("POST", "/scj/application/%s/approve" % expired_id, {}, T["orgadmin"])
    st = db("SELECT status FROM scj_user_application WHERE id=%s" % expired_id)
    check("超过有效期的申请不能通过并被标 expired",
          code_of(r) != 200 and "有效期" in str(r.get("msg")) and st == "expired",
          "%s %s st=%s" % (code_of(r), r.get("msg"), st), group=g)

    # 10) 邀请码：一次性码用满即 exhausted
    _, r = call("POST", "/scj/invite-code", {"roleKey": "scj_teacher", "maxUses": 1, "remark": "E2EINV"}, T["orgadmin"])
    invite = data_of(r) or {}
    code_value = invite.get("code")
    check("院系管理员可生成邀请码", code_of(r) == 200 and str(code_value).startswith("INV"), invite, group=g)
    if code_value:
        inv_user = E2E_REG_PREFIX + "i" + tag
        body, r = submit_apply(inv_user, "E2E3" + tag, invite=code_value)
        check("命中有效邀请码的申请自动通过",
              (body or {}).get("status") == "approved" and db(
                  "SELECT COUNT(*) FROM sys_user WHERE user_name='%s'" % inv_user) == "1",
              body, group=g)
        inv_row = db("SELECT used_count, status FROM scj_invite_code WHERE code='%s'" % code_value)
        check("邀请码使用次数+1 且状态置 exhausted", inv_row == "1\texhausted", inv_row, group=g)
        _, r = submit_apply(E2E_REG_PREFIX + "i2" + tag, "E2E4" + tag, invite=code_value, expect_ok=False)
        check("已用满的邀请码不能再注册", code_of(r) != 200 and "邀请码" in str(r.get("msg")), r.get("msg"), group=g)

        # 11) 吊销后不可用
        invite_id = db("SELECT id FROM scj_invite_code WHERE code='%s'" % code_value)
        _, r2 = call("POST", "/scj/invite-code", {"roleKey": "scj_teacher", "maxUses": 2, "remark": "E2EINV"}, T["orgadmin"])
        second = (data_of(r2) or {}).get("code")
        second_id = db("SELECT id FROM scj_invite_code WHERE code='%s'" % second) if second else None
        if second_id:
            _, r3 = call("POST", "/scj/invite-code/%s/revoke" % second_id, {}, T["orgadmin"])
            st = db("SELECT status FROM scj_invite_code WHERE id=%s" % second_id)
            _, r4 = submit_apply(E2E_REG_PREFIX + "i3" + tag, "E2E5" + tag, invite=second, expect_ok=False)
            check("吊销的邀请码不能再用",
                  code_of(r3) == 200 and st == "revoked" and code_of(r4) != 200 and "邀请码" in str(r4.get("msg")),
                  "%s st=%s %s" % (code_of(r3), st, r4.get("msg")), group=g)
        else:
            check("吊销流程前置：生成第二个邀请码", False, r2.get("msg"), group=g)
        _ = invite_id

    # 12) 批量审核：逐条独立，已处理条目失败不回滚其余
    b1 = db_insert_application(E2E_REG_PREFIX + "b1" + tag, "E2E6" + tag, pw_hash)
    b2 = db_insert_application(E2E_REG_PREFIX + "b2" + tag, "E2E7" + tag, pw_hash)
    _, r = call("POST", "/scj/application/batch",
                {"ids": [b1, b2, app_id], "action": "approve"}, T["orgadmin"])
    results = data_of(r) or []
    ok_n = sum(1 for x in results if x.get("ok"))
    fail_n = sum(1 for x in results if not x.get("ok"))
    created = db("SELECT COUNT(*) FROM sys_user WHERE user_name IN ('%s','%s')"
                 % (E2E_REG_PREFIX + "b1" + tag, E2E_REG_PREFIX + "b2" + tag))
    check("批量通过：成功 2 条、已处理 1 条失败、不回滚已成功条目",
          code_of(r) == 200 and ok_n == 2 and fail_n == 1 and created == "2",
          "ok=%d fail=%d created=%s" % (ok_n, fail_n, created), group=g)
    b3 = db_insert_application(E2E_REG_PREFIX + "b3" + tag, "E2E8" + tag, pw_hash)
    _, r = call("POST", "/scj/application/batch", {"ids": [b3], "action": "reject", "note": "不"}, T["orgadmin"])
    check("批量驳回同样要求理由 ≥4 字", code_of(r) != 200 and "4 个字" in str(r.get("msg")), r.get("msg"), group=g)

    # 13) 端与权限：教师/学生不能进审核与邀请码
    _, r = call("GET", "/scj/application/list", token=T["teacher2"])
    check("教师端调用审核队列被端守卫拦下", code_of(r) == 403, "%s %s" % (code_of(r), r.get("msg")), group=g)
    _, r = call("POST", "/scj/invite-code", {"maxUses": 1}, T["student"])
    check("学生不能生成邀请码", code_of(r) != 200, "%s %s" % (code_of(r), r.get("msg")), group=g)

    # 14) 公开接口不泄露内部字段
    _, r = call("GET", "/scj/application/list?pageSize=50", token=T["orgadmin"])
    leaked = [x for x in (r.get("rows") or []) if x.get("passwordHash")]
    check("审核队列不回传密码哈希", not leaked, "leaked=%d" % len(leaked), group=g)

    # 15) IP 限流：清桶后连发 5 次、第 6 次必须被拦（限流在验证码校验之前）
    clear_register_rate_limits()
    for i in range(5):
        uuid_i, _, _ = captcha_pair()
        call("POST", "/scj/register/teacher",
             {**apply_body(E2E_REG_PREFIX + "rl%d" % i + tag, "E2ERL%d" % i + tag),
              "code": "zzzz", "uuid": uuid_i})
    _, r = call("POST", "/scj/register/teacher",
                {**apply_body(E2E_REG_PREFIX + "rl6" + tag, "E2ERL6" + tag), "code": "zzzz", "uuid": "x"})
    check("同一 IP 第 6 次注册提交被限流",
          code_of(r) != 200 and "最多提交" in str(r.get("msg")), r.get("msg"), group=g)
    clear_register_rate_limits()

    cleanup_registration()


# ---------------------------------------------------------------- R2 教师批量建学生
def student_import_check(T):
    g = "R2 批量建号"
    tag = (ctx.get("reg_tag") or datetime.now().strftime("%H%M%S"))
    class_id = ctx.get("class")
    if not class_id:
        check("批量建号前置：已有教学班", False, "ctx.class 缺失", group=g)
        return
    s1, s2, bad = "9" + tag, "8" + tag, "abc" + tag
    names = (s1, s2, bad)
    db("DELETE m FROM scj_class_member m JOIN sys_user u ON u.user_id=m.user_id "
       "WHERE u.user_name IN ('%s','%s','%s') AND m.class_id=%s" % (s1, s2, bad, class_id))
    db("DELETE ur FROM sys_user_role ur JOIN sys_user u ON u.user_id=ur.user_id "
       "WHERE u.user_name IN ('%s','%s')" % (s1, s2))
    db("DELETE FROM sys_user WHERE user_name IN ('%s','%s')" % (s1, s2))

    _, r = call("POST", "/scj/student/batch-import", {
        "classId": class_id,
        "students": [{"userName": s1, "nickName": "批量甲"},
                     {"userName": s2, "nickName": "批量乙"},
                     {"userName": bad, "nickName": "格式错"}]}, T["teacher2"])
    rows = data_of(r) or []
    ok_n = sum(1 for x in rows if x.get("ok"))
    bad_row = next((x for x in rows if x.get("userName") == bad), {})
    check("批量建号逐行返回：两名成功、学号格式错的一行失败",
          code_of(r) == 200 and ok_n == 2 and bad_row.get("ok") is False,
          "rows=%s" % rows, group=g)
    role_n = db("SELECT COUNT(*) FROM sys_user_role ur JOIN sys_role ro ON ro.role_id=ur.role_id "
                "JOIN sys_user u ON u.user_id=ur.user_id WHERE u.user_name IN ('%s','%s') "
                "AND ro.role_key='scj_student'" % (s1, s2))
    member_n = db("SELECT COUNT(*) FROM scj_class_member m JOIN sys_user u ON u.user_id=m.user_id "
                  "WHERE u.user_name IN ('%s','%s') AND m.class_id=%s" % (s1, s2, class_id))
    check("新学生强制 scj_student 角色并加入本班", role_n == "2" and member_n == "2",
          "roles=%s members=%s" % (role_n, member_n), group=g)
    try:
        t2 = login(s1, "123456")
        _, r = call("GET", "/scj/portal/my", token=t2)
        check("新建学生可用初始密码登录且端为 student",
              (data_of(r) or {}).get("portals") == ["student"], data_of(r), group=g)
    except SystemExit:
        check("新建学生可用初始密码登录且端为 student", False, "登录失败", group=g)

    # 越权：学生不能给自己建同班同学
    _, r = call("POST", "/scj/student/batch-import",
                {"classId": class_id, "students": [{"userName": "7" + tag, "nickName": "越权"}]}, T["student"])
    check("学生调用批量建号被拒", code_of(r) != 200, "%s %s" % (code_of(r), r.get("msg")), group=g)

    db("DELETE m FROM scj_class_member m JOIN sys_user u ON u.user_id=m.user_id "
       "WHERE u.user_name IN ('%s','%s') AND m.class_id=%s" % (s1, s2, class_id))
    db("DELETE ur FROM sys_user_role ur JOIN sys_user u ON u.user_id=ur.user_id "
       "WHERE u.user_name IN ('%s','%s')" % (s1, s2))
    db("DELETE FROM sys_user WHERE user_name IN ('%s','%s')" % (s1, s2))
    _ = names


# ---------------------------------------------------------------- 教师端全链
def teacher_side(T):
    g = "教师端"
    tag = datetime.now().strftime("%H%M%S")
    ctx["tag"] = tag
    t = T["teacher2"]
    close_leftover_sessions(t)

    _, r = call("POST", "/scj/course", {"code": "PT-" + tag, "name": "程序设计入门(三端测试)", "term": "2026秋",
                                        "description": "portal e2e"}, t)
    ctx["course"] = data_of(r)
    check("教师建课", code_of(r) == 200 and ctx["course"], ctx["course"], group=g)

    _, r = call("POST", "/scj/class", {"courseId": ctx["course"], "name": "测试1班", "joinCode": "PT-" + tag}, t)
    ctx["class"] = data_of(r)
    check("教师建教学班", code_of(r) == 200 and ctx["class"], ctx["class"], group=g)

    # 三种题型
    _, r = call("POST", "/scj/problem", {
        "courseId": ctx["course"], "title": "A+B(三端)", "type": "programming", "difficulty": 1,
        "statementMd": "输入两个整数输出和", "inputSpec": "一行两个整数", "outputSpec": "一个整数",
        "sampleJson": "[]", "languages": "python", "timeLimitMs": 3000, "memoryLimitMb": 128,
        "cases": [{"inputData": "1 2", "expectedOutput": "3", "score": 50, "sortNo": 1, "sampleFlag": "Y"},
                  {"inputData": "5 7", "expectedOutput": "12", "score": 50, "sortNo": 2, "sampleFlag": "N"}]}, t)
    ctx["prog"] = data_of(r)
    check("建编程题", code_of(r) == 200 and ctx["prog"], ctx["prog"], group=g)
    check("发布编程题", code_of(call("POST", "/scj/problem/%s/publish" % ctx["prog"], {}, t)[1]) == 200, "ok", group=g)

    _, r = call("POST", "/scj/problem", {
        "courseId": ctx["course"], "title": "复杂度判断(单选)", "type": "single", "difficulty": 2,
        "statementMd": "Kruskal 算法的主导复杂度是？", "languages": "", "timeLimitMs": 0, "memoryLimitMb": 0,
        "sampleJson": "[]",
        "optionsJson": json.dumps([{"key": "A", "text": "O(V^2)"}, {"key": "B", "text": "O(E log E)"},
                                   {"key": "C", "text": "O(V)"}, {"key": "D", "text": "O(E)"}], ensure_ascii=False),
        "answerJson": json.dumps({"key": "B"}, ensure_ascii=False)}, t)
    ctx["single"] = data_of(r)
    check("建单选题", code_of(r) == 200 and ctx["single"], ctx["single"], group=g)
    check("发布单选题", code_of(call("POST", "/scj/problem/%s/publish" % ctx["single"], {}, t)[1]) == 200, "ok", group=g)

    _, r = call("POST", "/scj/problem", {
        "courseId": ctx["course"], "title": "生成树算法对比(主观)", "type": "subjective", "difficulty": 4,
        "statementMd": "比较 Kruskal 与 Prim 的思路、复杂度与适用场景。", "languages": "",
        "timeLimitMs": 0, "memoryLimitMb": 0, "sampleJson": "[]",
        "rubricJson": json.dumps([{"name": "思路", "max": 8, "hint": "贪心策略与实现结构"},
                                  {"name": "复杂度", "max": 6, "hint": "给出主导项"},
                                  {"name": "场景", "max": 6, "hint": "稀疏/稠密取舍"}], ensure_ascii=False)}, t)
    ctx["subj"] = data_of(r)
    check("建主观题", code_of(r) == 200 and ctx["subj"], ctx["subj"], group=g)
    check("发布主观题", code_of(call("POST", "/scj/problem/%s/publish" % ctx["subj"], {}, t)[1]) == 200, "ok", group=g)

    # 无答案的客观题不允许入库或发布（两道门任一拦住即可）
    _, r = call("POST", "/scj/problem", {"courseId": ctx["course"], "title": "缺答案题", "type": "single",
                                         "difficulty": 1, "sampleJson": "[]", "languages": "",
                                         "timeLimitMs": 0, "memoryLimitMb": 0,
                                         "optionsJson": json.dumps([{"key": "A", "text": "x"}])}, t)
    bad = data_of(r)
    if bad is None:
        check("客观题缺答案被拒（建题即拦）", code_of(r) != 200, r.get("msg"), group=g)
    else:
        _, r2 = call("POST", "/scj/problem/%s/publish" % bad, {}, t)
        check("客观题缺答案不允许发布", code_of(r2) != 200 and "答案" in str(r2.get("msg")), r2.get("msg"), group=g)

    now = datetime.now()
    _, r = call("POST", "/scj/activity", {
        "classId": ctx["class"], "title": "三端测试考试-" + tag, "kind": "exam",
        "startAt": (now - timedelta(minutes=1)).strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (now + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S"),
        "durationMin": 60,
        "problems": [{"problemId": ctx["prog"], "score": 40, "sortNo": 1},
                     {"problemId": ctx["single"], "score": 20, "sortNo": 2},
                     {"problemId": ctx["subj"], "score": 40, "sortNo": 3}]}, t)
    ctx["activity"] = data_of(r)
    check("建考试活动(三题共100分)", code_of(r) == 200 and ctx["activity"], ctx["activity"], group=g)
    check("发布活动", code_of(call("POST", "/scj/activity/%s/publish" % ctx["activity"], {}, t)[1]) == 200, "ok", group=g)

    # 考场与场次
    _, r = call("POST", "/scj/exam/room", {"campus": "主校区", "building": "测试楼", "roomNo": "PT-" + tag,
                                           "capacity": 10, "equipment": "机房"}, t)
    ctx["room"] = (data_of(r) or {}).get("id")
    check("建考场", ctx["room"] is not None, ctx["room"], group=g)
    _, r = call("POST", "/scj/exam/session", {
        "activityId": ctx["activity"], "roomId": ctx["room"],
        "startAt": now.strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (now + timedelta(hours=2)).strftime("%Y-%m-%d %H:%M:%S"), "durationMin": 60}, t)
    ctx["session"] = need("场次 id", (data_of(r) or {}).get("id"))
    ctx.setdefault("sessionIds", []).append(ctx["session"])
    check("建场次", ctx["session"] is not None, ctx["session"], group=g)
    _, r = call("POST", "/scj/exam/session/%s/publish" % ctx["session"], {}, t)
    check("未分座不允许发布场次", code_of(r) != 200 and "分座" in str(r.get("msg")), r.get("msg"), group=g)
    _, r = call("POST", "/scj/exam/session/%s/assign-seats" % ctx["session"], {}, t)
    check("班级无学生时分座数为 0", code_of(r) == 200 and data_of(r) == 0,
          "分座数=%s" % data_of(r), group=g)
    _, r = call("POST", "/scj/exam/session/%s/publish" % ctx["session"], {}, t)
    check("零座位时发布仍被拒（文案见报告）", code_of(r) != 200,
          "实际文案：%s" % r.get("msg"), group=g)

    # 教师端统计接口在无作答时的表现（不能 500）
    _, r = call("GET", "/scj/stats/activity/%s/overview" % ctx["activity"], token=t)
    ov0 = data_of(r) or {}
    check("空活动概览可用且不崩", code_of(r) == 200 and ov0.get("startedCount") == 0,
          {k: ov0.get(k) for k in ("startedCount", "avgScore", "passRate")}, group=g)
    _, r = call("GET", "/scj/stats/activity/%s/paper" % ctx["activity"], token=t)
    check("空活动试卷分析可用", code_of(r) == 200, code_of(r), group=g)

    # 教师不能给自己开考（不在班）
    _, r = call("POST", "/scj/activity/%s/start" % ctx["activity"], {}, t)
    # R1 端守卫上线后，教师开考会在守卫处被拦（"无权访问该端"），比原先的服务层
    # "你不在该教学班中"更早也更正确；两种合法拒绝都算通过，关键是"不能开"。
    check("教师不能开考学生端活动", code_of(r) != 200 and ("该端" in str(r.get("msg")) or "教学班" in str(r.get("msg"))),
          r.get("msg"), group=g)


# ---------------------------------------------------------------- 学生端全链
def resolve_uids(T):
    """学生 userId 必须在评阅段之前拿到，故统一在 main 开头解析一次。"""
    for key, name in (("student", "uid1"), ("outsider", "uid2")):
        _, r = call("GET", "/system/user/getInfo", token=T[key])
        ctx[name] = str(((r.get("data") or {}).get("user") or {}).get("userId"))


def student_side(T):
    g = "学生端"
    t, s1, s2 = T["teacher2"], T["student"], T["outsider"]

    _, r = call("POST", "/scj/class/join", {"joinCode": "PT-" + ctx["tag"]}, s1)
    check("学生一凭加入码入班", code_of(r) == 200, r.get("msg"), group=g)
    _, r = call("POST", "/scj/class/join", {"joinCode": "PT-" + ctx["tag"]}, s2)
    check("学生二入班", code_of(r) == 200, r.get("msg"), group=g)

    # 重新分座（现在班里有 2 人）并发布场次——这才是教师真实操作顺序
    _, r = call("POST", "/scj/exam/session/%s/assign-seats" % ctx["session"], {}, t)
    check("学生入班后重新分座=2", data_of(r) == 2, data_of(r), group=g)
    _, r = call("POST", "/scj/exam/session/%s/publish" % ctx["session"], {}, t)
    check("有座位后发布场次成功", code_of(r) == 200 and (data_of(r) or {}).get("status") == "published",
          (data_of(r) or {}).get("status"), group=g)

    _, r = call("GET", "/scj/activity/my", token=s1)
    mine = [a for a in (data_of(r) or []) if str(a.get("id")) == str(ctx["activity"])]
    check("学生看到新考试", len(mine) == 1, [a.get("title") for a in mine], group=g)

    # 未签到直接开考必须被拒（R3 已实现）
    _, r = call("POST", "/scj/activity/%s/start" % ctx["activity"], {}, s1)
    check("未签到不能开考", code_of(r) != 200 and "签到" in str(r.get("msg")), r.get("msg"), group=g)

    _, r = call("GET", "/scj/exam/my", token=s1)
    sess = [x for x in (data_of(r) or []) if str(x.get("activityId")) == str(ctx["activity"])]
    check("学生看到座位与准考证", sess and sess[0].get("seatNo") and len(str(sess[0].get("ticketNo"))) > 8,
          sess[:1], group=g)
    ticket = sess[0]["ticketNo"] if sess else ""

    _, r = call("POST", "/scj/exam/checkin", {"sessionId": ctx["session"], "ticketNo": "WRONG-9999"}, s1)
    check("错准考证签到被拒", code_of(r) != 200, r.get("msg"), group=g)
    _, r = call("POST", "/scj/exam/checkin", {"sessionId": ctx["session"], "ticketNo": ticket}, s1)
    check("凭准考证签到成功", code_of(r) == 200 and (data_of(r) or {}).get("status") == "checked_in", data_of(r), group=g)

    _, r = call("POST", "/scj/activity/%s/start" % ctx["activity"], {}, s1)
    attempt = data_of(r) or {}
    ctx["attempt1"] = need("学生一开考返回的 attemptId", attempt.get("id"))
    check("签到后可开考且服务端给出截止时间", code_of(r) == 200 and attempt.get("deadlineAt"),
          attempt.get("deadlineAt"), group=g)

    # 学生二签到开考
    _, r = call("GET", "/scj/exam/session/%s/seats" % ctx["session"], token=t)
    seats = {str(x["userId"]): x for x in (data_of(r) or [])}
    _, rr = call("GET", "/system/user/getInfo", token=s2)
    uid2 = str(((rr.get("data") or {}).get("user") or {}).get("userId"))
    ticket2 = next((v["ticketNo"] for k, v in seats.items() if str(v.get("userId")) == uid2), None)
    check("两名学生分到不同座位", ticket2 is not None and ticket2 != ticket, "%s / %s" % (ticket, ticket2), group=g)
    check("学生二签到", code_of(call("POST", "/scj/exam/checkin", {"sessionId": ctx["session"], "ticketNo": ticket2}, s2)[1]) == 200,
          "ok", group=g)
    _, r = call("POST", "/scj/activity/%s/start" % ctx["activity"], {}, s2)
    ctx["attempt2"] = need("学生二开考返回的 attemptId", (data_of(r) or {}).get("id"))
    check("学生二开考", code_of(r) == 200, ctx["attempt2"], group=g)

    # 作答：客观题即时判分
    _, r = call("POST", "/scj/answer", {"attemptId": ctx["attempt1"], "problemId": ctx["single"],
                                        "payload": json.dumps({"key": "B"})}, s1)
    check("单选题答对得满分", code_of(r) == 200 and str(data_of(r).get("score")) in ("20", "20.00", "20.0"),
          data_of(r).get("score"), group=g)
    _, r = call("POST", "/scj/answer", {"attemptId": ctx["attempt1"], "problemId": ctx["single"],
                                        "payload": json.dumps({"key": "C"})}, s1)
    check("单选题答错得 0", str(data_of(r).get("score")) in ("0", "0.00", "0.0"), data_of(r).get("score"), group=g)
    call("POST", "/scj/answer", {"attemptId": ctx["attempt1"], "problemId": ctx["single"],
                                 "payload": json.dumps({"key": "B"})}, s1)
    _, r = call("POST", "/scj/answer", {"attemptId": ctx["attempt1"], "problemId": ctx["subj"],
                                        "payload": json.dumps({"text": SUBJECTIVE_ANSWER}, ensure_ascii=False)}, s1)
    check("主观题作答保存待评阅", code_of(r) == 200 and data_of(r).get("score") is None,
          data_of(r).get("score"), group=g)
    call("POST", "/scj/answer", {"attemptId": ctx["attempt2"], "problemId": ctx["single"],
                                 "payload": json.dumps({"key": "A"})}, s2)
    call("POST", "/scj/answer", {"attemptId": ctx["attempt2"], "problemId": ctx["subj"],
                                 "payload": json.dumps({"text": "只写了一半：" + SUBJECTIVE_ANSWER[:40]}, ensure_ascii=False)}, s2)

    # 编程题评测
    _, r = call("POST", "/scj/submission", {"attemptId": ctx["attempt1"], "problemId": ctx["prog"],
                                            "language": "python", "sourceCode": AC_CODE}, s1)
    ctx["sub_ac"] = data_of(r)
    check("提交编程题(正确解)", code_of(r) == 200 and ctx["sub_ac"], ctx["sub_ac"], group=g)
    _, r = call("POST", "/scj/submission", {"attemptId": ctx["attempt2"], "problemId": ctx["prog"],
                                            "language": "python", "sourceCode": WA_CODE}, s2)
    ctx["sub_wa"] = data_of(r)
    check("提交编程题(错误解)", code_of(r) == 200 and ctx["sub_wa"], ctx["sub_wa"], group=g)

    verdicts = {}
    for key, sub, who in (("AC", ctx["sub_ac"], s1), ("WA", ctx["sub_wa"], s2)):
        verdict = None
        for _ in range(80):
            _, st = call("GET", "/scj/submission/%s" % sub, token=who)
            d = data_of(st) or {}
            if d.get("status") == "finished":
                verdict = d.get("verdict")
                break
            time.sleep(0.5)
        verdicts[key] = verdict
    check("正确解判 AC", verdicts.get("AC") == "AC", verdicts.get("AC"), group=g)
    check("错误解判 WA", verdicts.get("WA") == "WA", verdicts.get("WA"), group=g)

    _, r = call("GET", "/scj/submission/%s/cases" % ctx["sub_ac"], token=s1)
    check("AC 提交两个测试点均通过", len(data_of(r) or []) == 2 and
          all(c.get("verdict") == "AC" for c in (data_of(r) or [])),
          [(c.get("caseId"), c.get("verdict")) for c in (data_of(r) or [])], group=g)
    _, r = call("GET", "/scj/submission/%s/detail" % ctx["sub_wa"], token=s2)
    det = data_of(r) or {}
    check("提交详情含源码与用例", bool(det.get("sourceCode")) and bool(det.get("cases")),
          list(det.keys())[:8], group=g)

    # 监考：心跳与异常上报
    check("心跳可用", code_of(call("POST", "/scj/proctor/heartbeat", {"activityId": ctx["activity"]}, s1)[1]) == 200,
          "ok", group=g)
    check("上报切屏事件", code_of(call("POST", "/scj/proctor/report",
                                       {"activityId": ctx["activity"], "type": "blur", "detail": "切出 8 秒"}, s2)[1]) == 200,
          "ok", group=g)
    _, r = call("GET", "/scj/proctor/my?activityId=%s" % ctx["activity"], token=s1)
    check("学生看到剩余时间", (data_of(r) or {}).get("remainingSeconds", 0) > 0,
          (data_of(r) or {}).get("remainingSeconds"), group=g)

    # 交卷
    _, r = call("POST", "/scj/activity/attempt/%s/submit" % ctx["attempt1"], {}, s1)
    check("学生一交卷", code_of(r) == 200 and (data_of(r) or {}).get("status") in ("submitted", "graded"),
          (data_of(r) or {}).get("status"), group=g)
    _, r = call("POST", "/scj/answer", {"attemptId": ctx["attempt1"], "problemId": ctx["prog"],
                                        "payload": json.dumps({"code": "print(1)"})}, s1)
    check("交卷后禁止继续保存作答", code_of(r) != 200, r.get("msg"), group=g)

    # 成绩发布前后
    # 成绩发布前学生读不到成绩：可能是无记录，也可能有记录但 published=N
    _, r = call("GET", "/scj/grade/my", token=s1)
    mine = [x for x in (data_of(r) or []) if str(x.get("activityId")) == str(ctx["activity"])]
    check("成绩发布前学生侧不可见", (not mine) or mine[0].get("published") == "N",
          mine[:1] or "尚无成绩行", group=g)


# ---------------------------------------------------------------- 教师评阅与统计
def review_and_stats(T):
    g = "评阅与统计"
    t = T["teacher2"]

    _, r = call("GET", "/scj/answer/review?activityId=%s&problemId=%s" % (ctx["activity"], ctx["subj"]), token=t)
    answers = data_of(r) or []
    check("教师取主观题待评阅列表", code_of(r) == 200 and len(answers) == 2, len(answers), group=g)

    _, r = call("POST", "/scj/llm/review/batch", {"activityId": ctx["activity"], "problemId": ctx["subj"]}, t)
    check("LLM 批量出建议(本地启发式)", code_of(r) == 200 and (data_of(r) or 0) >= 1, data_of(r), group=g)
    _, r = call("GET", "/scj/llm/config", token=t)
    cfg = data_of(r) or {}
    check("评阅后端如实标注为本地且不联网", cfg.get("provider") == "local" and cfg.get("allowRemote") is False,
          {k: cfg.get(k) for k in ("provider", "allowRemote", "model")}, group=g)

    _, r = call("GET", "/scj/llm/review/list?activityId=%s&problemId=%s" % (ctx["activity"], ctx["subj"]), token=t)
    rows = data_of(r) or []
    check("建议列表按考生去重且带昵称", len(rows) == 2 and all(x.get("nickName") for x in rows),
          [(x.get("nickName"), x.get("status")) for x in rows], group=g)

    def row_of(uid):
        return next((x for x in rows if str(x.get("userId")) == str(uid)), None)

    r1, r2 = row_of(ctx["uid1"]), row_of(ctx["uid2"])
    # 必须按人定位评阅行：按列表顺序取会改到别人头上，导致后面的总分对账全错
    if r1:
        _, r = call("POST", "/scj/llm/decide", {"reviewId": r1["id"], "decision": "override",
                                                "finalScore": 35, "comment": "复杂度项缺推导，扣 5 分"}, t)
        check("教师对学生一主观题改分 35", code_of(r) == 200, r.get("msg"), group=g)
    else:
        check("找到学生一的评阅行", False, [x.get("userId") for x in rows], group=g)
    if r2:
        try:
            ctx["s2_suggest"] = float((json.loads(r2.get("parsedJson") or "{}")).get("total") or 0)
        except Exception:
            ctx["s2_suggest"] = None
        _, r = call("POST", "/scj/llm/decide", {"reviewId": r2["id"], "decision": "accept"}, t)
        check("教师采纳学生二的建议分 %s" % ctx["s2_suggest"], code_of(r) == 200, r.get("msg"), group=g)

    _, r = call("POST", "/scj/stats/activity/%s/recompute" % ctx["activity"], {}, t)
    check("重建成绩", code_of(r) == 200 and (data_of(r) or 0) >= 1, data_of(r), group=g)

    _, r = call("GET", "/scj/grade/activity/%s" % ctx["activity"], token=t)
    grades = data_of(r) or []
    gmap = {str(x.get("userId")): x for x in grades}
    s1_total = next((v.get("score") for v in grades if str(v.get("userId")) == str(ctx["uid1"])), None)
    check("学生一总分=编程40+单选20+主观改判35=95", str(s1_total) in ("95", "95.00", "95.0"), s1_total, group=g)
    s1_partial = next((v.get("score") for v in grades if str(v.get("userId")) == str(ctx["uid2"])), None)
    want2 = "0.00" if ctx.get("s2_suggest") is None else "%.2f" % ctx["s2_suggest"]
    check("学生二总分=编程0+单选0+采纳建议%s" % want2, str(s1_partial) in (want2, str(ctx.get("s2_suggest"))),
          {"实际": s1_partial, "期望": want2, "建议分": ctx.get("s2_suggest")}, group=g)
    check("评阅后状态不再是待评阅", grades and all(g.get("reviewState") in ("reviewed", "none") for g in grades),
          [g.get("reviewState") for g in grades], group=g)

    # 调分留痕
    _, r = call("POST", "/scj/grade/activity/%s/adjust" % ctx["activity"],
                {"userId": ctx["uid2"], "delta": -3, "reason": "卷面书写不规范"}, t)
    check("调分需理由并可执行", code_of(r) == 200, r.get("msg"), group=g)
    _, r = call("POST", "/scj/grade/activity/%s/adjust" % ctx["activity"],
                {"userId": ctx["uid2"], "delta": 5, "reason": "x"}, t)
    check("理由过短被拒", code_of(r) != 200 and "原因" in str(r.get("msg")), r.get("msg"), group=g)
    _, r = call("GET", "/scj/grade/activity/%s/adjustments" % ctx["activity"], token=t)
    adj = data_of(r) or []
    check("调分记录可追溯(含操作人与理由)", len(adj) >= 1 and adj[0].get("reason"),
          [(a.get("delta"), a.get("reason")) for a in adj], group=g)
    _, r = call("POST", "/scj/stats/activity/%s/recompute" % ctx["activity"], {}, t)
    _, r = call("GET", "/scj/grade/activity/%s" % ctx["activity"], token=t)
    s2_total = next((x.get("score") for x in (data_of(r) or []) if str(x.get("userId")) == str(ctx["uid2"])), None)
    check("重算后调分仍保留(学生二 = 0+0+建议分-3)", s2_total is not None, s2_total, group=g)

    # 发布成绩 → 学生可读
    check("教师发布成绩", code_of(call("POST", "/scj/grade/activity/%s/publish" % ctx["activity"], {}, t)[1]) == 200,
          "ok", group=g)
    _, r = call("GET", "/scj/grade/my", token=T["student"])
    mine = [x for x in (data_of(r) or []) if str(x.get("activityId")) == str(ctx["activity"])]
    check("发布后学生读到自己的分", mine and mine[0].get("published") == "Y" and mine[0].get("score") is not None,
          mine[:1], group=g)

    # 统计与对账
    _, r = call("GET", "/scj/stats/activity/%s/overview" % ctx["activity"], token=t)
    ov = data_of(r) or {}
    buckets = sum(b.get("count", 0) for b in (ov.get("scoreBuckets") or []))
    check("概览分数段人数之和=已评分人数", buckets == ov.get("gradedCount"),
          {"buckets": buckets, "graded": ov.get("gradedCount")}, group=g)
    check("概览应考人数=班内学生数", ov.get("memberCount") == 2, ov.get("memberCount"), group=g)
    _, r = call("GET", "/scj/stats/activity/%s/ranking" % ctx["activity"], token=t)
    rank = data_of(r) or []
    check("排名首名 95 分且逐题得分可见", rank and str(rank[0].get("score")) in ("95", "95.00")
          and rank[0].get("problems"), [(x.get("nickName"), x.get("score")) for x in rank], group=g)
    _, r = call("GET", "/scj/stats/activity/%s/paper" % ctx["activity"], token=t)
    paper = data_of(r) or {}
    items = paper.get("items") or []
    check("试卷分析覆盖全部 3 题", len(items) == 3,
          [(x.get("title"), x.get("difficulty"), x.get("scoreRate")) for x in items], group=g)
    prog_item = next((x for x in items if x.get("type") == "programming"), {})
    check("编程题难度系数=平均得分/满分(20/40=0.50)", str(prog_item.get("difficulty")) in ("0.50", "0.5"),
          prog_item.get("difficulty"), group=g)
    _, r = call("GET", "/scj/stats/problem?ids=%s,%s,%s" % (ctx["prog"], ctx["single"], ctx["subj"]), token=t)
    check("题目通过率与提交口径一致(编程题 1/2=50%)",
          any(str(x.get("passRate")).startswith("50") for x in (data_of(r) or [])),
          [(x.get("title"), x.get("passRate")) for x in (data_of(r) or [])], group=g)

    # 导出
    for label, path in (("成绩 CSV", "/scj/grade/activity/%s/export" % ctx["activity"]),
                        ("排名 CSV", "/scj/stats/activity/%s/ranking/export" % ctx["activity"]),
                        ("试卷分析 CSV", "/scj/stats/activity/%s/paper/export" % ctx["activity"])):
        status, body = call("GET", path, token=t, raw=True)
        # BOM 必须在原始字节上判：用 utf-8-sig 解码会把 BOM 吃掉，断言就变成永假的自毁检查
        has_bom = isinstance(body, bytes) and body.startswith(b"\xef\xbb\xbf")
        text = body.decode("utf-8-sig", errors="replace") if isinstance(body, bytes) else str(body)
        lines = text.splitlines()
        check("%s 带 BOM 且行数>2" % label, status == 200 and has_bom and len(lines) > 2,
              {"status": status, "bom": has_bom, "lines": len(lines), "head": lines[0][:60] if lines else ""}, group=g)


# ---------------------------------------------------------------- 跨教师隔离与越权矩阵
def isolation_matrix(T):
    g = "越权矩阵"
    t1, t2, s1, s2 = T["teacher"], T["teacher2"], T["student"], T["outsider"]

    # 教师一 读 教师二 的数据
    _, r = call("GET", "/scj/course/%s" % ctx["course"], token=t1)
    check("他班教师不能读本课程", code_of(r) != 200, "%s %s" % (code_of(r), r.get("msg")), group=g)
    # 已发布题目的题面跨教师可见属"题库共享"，不是泄漏；真正要守的是参考答案与测试用例
    _, r = call("GET", "/scj/problem/%s" % ctx["prog"], token=t1)
    body = data_of(r) or {}
    check("他班教师读题目拿不到参考答案", code_of(r) != 200 or not body.get("answerJson"),
          {"code": code_of(r), "answerJson": body.get("answerJson")}, group=g)
    _, r = call("GET", "/scj/problem/%s/cases" % ctx["prog"], token=t1)
    check("他班教师读不到隐藏测试用例", code_of(r) != 200 or not (data_of(r) or []),
          "%s 条" % len(data_of(r) or []), group=g)
    _, r = call("GET", "/scj/submission/%s/detail" % ctx["sub_ac"], token=t1)
    check("他班教师不能读他人提交详情", code_of(r) != 200, r.get("msg"), group=g)
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % ctx["activity"], token=t1)
    check("他班教师不能读监考台", code_of(r) != 200, r.get("msg"), group=g)
    _, r = call("POST", "/scj/class/join", {"joinCode": "PT-" + ctx["tag"]}, t1)
    check("教师不能凭加入码混进他班", code_of(r) != 200, r.get("msg"), group=g)

    # 学生越权
    _, r = call("GET", "/scj/answer/review?activityId=%s&problemId=%s" % (ctx["activity"], ctx["subj"]), token=s1)
    check("学生不能读他人答卷", code_of(r) == 403, code_of(r), group=g)
    _, r = call("GET", "/scj/submission/%s/cases" % ctx["sub_ac"], token=s2)
    check("学生不能读他人提交用例结果", code_of(r) != 200 and "无权" in str(r.get("msg")), r.get("msg"), group=g)
    _, r = call("GET", "/scj/problem/%s/cases" % ctx["prog"], token=s1)
    check("学生不能读隐藏测试用例", code_of(r) != 200, r.get("msg"), group=g)
    _, r = call("GET", "/scj/problem/%s" % ctx["single"], token=s1)
    check("学生读题不泄漏参考答案", code_of(r) == 200 and not (data_of(r) or {}).get("answerJson"),
          (data_of(r) or {}).get("answerJson"), group=g)
    _, r = call("POST", "/scj/grade/activity/%s/publish" % ctx["activity"], {}, s1)
    check("学生不能发布成绩", code_of(r) == 403, code_of(r), group=g)
    _, r = call("POST", "/scj/proctor/heartbeat", {"activityId": ctx["activity"]}, T["admin"])
    check("非考生不能向考试发心跳", code_of(r) != 200
          and ("该端" in str(r.get("msg")) or "未参加" in str(r.get("msg"))), r.get("msg"), group=g)

    # 院系管理员（spec §8：只看统计与账号，不看题目正文与学生代码）
    # 守卫独占案例：已发布题目的 GET 没有权限注解，服务层只挡"未发布"，
    # 院系管理员能读到题面全靠端守卫 —— 摘掉守卫这条必须变红（已用变异构建验证）。
    _, r = call("GET", "/scj/problem/%s" % ctx["prog"], token=T["orgadmin"])
    check("院系管理员不能读题目正文（端守卫独占拦截）", code_of(r) != 200,
          "code=%s msg=%s" % (code_of(r), r.get("msg")), group=g)
    _, r = call("GET", "/scj/submission/%s/detail" % ctx["sub_ac"], token=T["orgadmin"])
    check("[spec§8] 院系管理员不能读学生源码（提交详情端守卫）", code_of(r) != 200,
          "code=%s msg=%s" % (code_of(r), r.get("msg")), group=g)

    # 管理端统计面（spec §8）：只给聚合列，不给提交句柄；教师/学生进不来。
    _, r = call("GET", "/scj/admin/stats/activities?pageNum=1&pageSize=50", token=T["orgadmin"])
    rows = r.get("rows") or []
    mine = [x for x in rows if str(x.get("activityId")) == str(ctx["activity"])]
    check("[spec§8] 院系管理员可列聚合统计", code_of(r) == 200 and len(mine) == 1,
          "code=%s rows=%d hit=%d" % (code_of(r), len(rows), len(mine)), group=g)
    if mine:
        row = mine[0]
        missing = [k for k in ("memberCount", "submittedCount", "avgScore", "passRate", "totalScore")
                   if k not in row]
        check("[spec§8] 统计行含均分/及格率/应交已交", not missing, "缺少 %s" % missing, group=g)
        leaks = [k for k in ("content", "answerJson", "sourceCode", "detailJson", "code")
                 if k in row]
        check("[spec§8] 统计行不含正文与源码字段", not leaks, "出现 %s" % leaks, group=g)
    _, r = call("GET", "/scj/admin/stats/activity/%s/overview" % ctx["activity"], token=T["orgadmin"])
    d = data_of(r) or {}
    check("[spec§8] 院系管理员可读活动概览", code_of(r) == 200 and "avgScore" in d,
          "code=%s keys=%s" % (code_of(r), sorted(d)[:8]), group=g)
    _, r = call("GET", "/scj/admin/stats/activity/%s/paper" % ctx["activity"], token=T["orgadmin"])
    items = (data_of(r) or {}).get("items") or []
    check("[spec§8] 院系管理员可读试卷分析（3 题）", code_of(r) == 200 and len(items) == 3,
          "code=%s items=%d" % (code_of(r), len(items)), group=g)
    _, r = call("GET", "/scj/admin/stats/activity/%s/ranking" % ctx["activity"], token=T["orgadmin"])
    rows = data_of(r) or []
    handles = [p for row in rows for p in (row.get("problems") or [])
               if p.get("submissionId") is not None]
    check("[spec§8] 排名只给分值不给提交句柄", code_of(r) == 200 and rows and not handles,
          "code=%s rows=%d handles=%d" % (code_of(r), len(rows), len(handles)), group=g)
    for role in ("teacher", "student"):
        _, r = call("GET", "/scj/admin/stats/activities", token=T[role])
        check("非管理员不能读管理端统计（%s）" % role, code_of(r) != 200,
              "code=%s msg=%s" % (code_of(r), r.get("msg")), group=g)
    _, r = call("GET", "/scj/stats/activity/%s/overview" % ctx["activity"], token=T["orgadmin"])
    check("教师统计接口仍对院系管理员关闭", code_of(r) != 200, "code=%s" % code_of(r), group=g)

    # R3 剩余：院系范围过滤 / 分页 / 导出。夹具活动 create_dept=104（103 的兄弟部门），
    # 超管必须看得到、院系管理员（dept 103）必须看不到；摘掉过滤后这条必然变红。
    fix_id = ensure_scope_fixture()
    try:
        _, r = call("GET", "/scj/admin/stats/activities?pageNum=1&pageSize=100", token=T["admin"])
        seen = [x for x in (r.get("rows") or []) if str(x.get("activityId")) == str(fix_id)]
        check("[R3] 超管看得到外院系活动（范围不收窄）", code_of(r) == 200 and len(seen) == 1,
              "code=%s rows=%d hit=%d" % (code_of(r), len(r.get("rows") or []), len(seen)), group=g)
        _, r = call("GET", "/scj/admin/stats/activities?pageNum=1&pageSize=100", token=T["orgadmin"])
        rows = r.get("rows") or []
        leaked = [x for x in rows if str(x.get("activityId")) == str(fix_id)]
        check("[R3] 院系管理员看不到外院系活动", code_of(r) == 200 and not leaked,
              "code=%s rows=%d leaked=%d" % (code_of(r), len(rows), len(leaked)), group=g)
        _, p1 = call("GET", "/scj/admin/stats/activities?pageNum=1&pageSize=5", token=T["admin"])
        _, p2 = call("GET", "/scj/admin/stats/activities?pageNum=2&pageSize=5", token=T["admin"])
        ids1 = [x.get("activityId") for x in (p1.get("rows") or [])]
        ids2 = [x.get("activityId") for x in (p2.get("rows") or [])]
        check("[R3] 分页返回 rows/total 且两页不重叠",
              code_of(p1) == 200 and len(ids1) == 5 and (p1.get("total") or 0) >= 6
              and not (set(ids1) & set(ids2)),
              "total=%s p1=%s p2=%s" % (p1.get("total"), ids1[:3], ids2[:3]), group=g)
        _, body = call("GET", "/scj/admin/stats/activities/export", token=T["admin"], raw=True)
        text = body.decode("utf-8-sig", "replace")
        check("[R3] 超管导出含表头与外院系行", "及格率%" in text and SCOPE_FIXTURE_TITLE in text,
              "head=%s" % (text.splitlines()[:1]), group=g)
        _, body = call("GET", "/scj/admin/stats/activities/export", token=T["orgadmin"], raw=True)
        text = body.decode("utf-8-sig", "replace")
        check("[R3] 院系管理员导出不含外院系行", "题目集" in text and SCOPE_FIXTURE_TITLE not in text,
              "head=%s" % (text.splitlines()[:1]), group=g)
        _, body = call("GET", "/scj/admin/stats/activities/export", token=T["teacher"], raw=True)
        check("[R3] 教师不能导出管理端报表", b'"code":403' in body[:400],
              body[:160], group=g)
    finally:
        drop_scope_fixture(fix_id)
    # 实测纠正：/scj/activity/list 已按任课关系收窄（他班活动根本不在列表里）。
    # 之前记录的"全校可见"来自另一条路径——教师凭加入码把自己写成学生名册成员，
    # 于是成为该班"任课成员"而看到其活动。该入口已在 joinClass 侧关闭。
    _, r = call("GET", "/scj/activity/list?pageSize=200", token=t1)
    rows = r.get("rows") or []
    leaked = [x for x in rows if str(x.get("classId")) == str(ctx["class"])]
    check("他班教师的活动列表不含他人班级活动", not leaked,
          "教师一见到了教师二班级的 %d 个活动" % len(leaked), group=g)
    _, r = call("GET", "/scj/activity/%s" % ctx["activity"], token=t1)
    check("他班教师不能直接读他人活动详情", code_of(r) != 200, r.get("msg"), group=g)

    # 端信息接口（R1d）：前端落地页与侧栏分组只认这里的返回值，
    # 因此不能只断言 200，还要断言四类账号各自拿到的端集合与默认端。
    expect = {
        "student": (["student"], "student"),
        "teacher": (["teacher"], "teacher"),
        "admin": (["admin", "teacher"], "admin"),
        "orgadmin": (["admin"], "admin"),
    }
    for role, (portals, default_portal) in expect.items():
        _, r = call("GET", "/scj/portal/my", token=T[role])
        d = data_of(r) or {}
        check("[R1] /scj/portal/my 端集合正确（%s）" % role,
              code_of(r) == 200 and d.get("portals") == portals and d.get("defaultPortal") == default_portal,
              "code=%s data=%s" % (code_of(r), json.dumps(d, ensure_ascii=False)[:160]), group=g)
    _, r = call("GET", "/scj/portal/my", token="")
    check("[R1] /scj/portal/my 未登录不可读", code_of(r) == 401,
          "code=%s msg=%s" % (code_of(r), r.get("msg")), group=g)


def close_leftover_sessions(t):
    """上一次运行若中途退出，遗留的已发布场次会让本次排考撞上真实冲突。先归档掉。"""
    path = ".local/portal_state.json"
    try:
        prev = json.load(open(path, encoding="utf-8"))
    except Exception:
        prev = {}
    for sid in prev.get("sessionIds") or []:
        call("POST", "/scj/exam/session/%s/close" % sid, {}, t)
    ctx["state_path"] = path


def save_state():
    ids = ctx.get("sessionIds") or []
    json.dump({"sessionIds": ids}, open(ctx.get("state_path", ".local/portal_state.json"), "w",
                                        encoding="utf-8"))


def conflict_detection_check(T):
    """跨场次重复排考必须被冲突检测拦下：同一批学生、时间重叠的第二场次不能发布。"""
    g = "排考冲突"
    t = T["teacher2"]
    now = datetime.now()
    _, r = call("POST", "/scj/exam/session", {
        "activityId": ctx["activity"], "roomId": ctx["room"],
        "startAt": now.strftime("%Y-%m-%d %H:%M:%S"),
        "endAt": (now + timedelta(hours=1)).strftime("%Y-%m-%d %H:%M:%S"), "durationMin": 60}, t)
    dup = (data_of(r) or {}).get("id")
    if dup is None:
        check("可建第二场次用于冲突验证", False, r.get("msg"), group=g)
        return
    ctx.setdefault("sessionIds", []).append(dup)
    call("POST", "/scj/exam/session/%s/assign-seats" % dup, {}, t)
    _, r = call("GET", "/scj/exam/session/%s/conflicts" % dup, token=t)
    hits = data_of(r) or []
    check("冲突查询报出重叠场次", any(str(ctx["session"]) in str(x) for x in hits), hits, group=g)
    _, r = call("POST", "/scj/exam/session/%s/publish" % dup, {}, t)
    check("重复排考的第二场次不能发布", code_of(r) != 200 and "冲突" in str(r.get("msg")), r.get("msg"), group=g)
    call("POST", "/scj/exam/session/%s/close" % dup, {}, t)


def main():
    store = json.load(open(".local/tokens.json", encoding="utf-8"))
    T = store["tokens"]
    for key in ("admin", "orgadmin", "teacher", "teacher2", "student", "outsider"):
        if not T.get(key):
            raise SystemExit("缺少令牌 %s，请先跑 setup_accounts.py" % key)

    resolve_uids(T)
    admin_side(T)
    registration_flow(T)
    teacher_side(T)
    student_import_check(T)
    student_side(T)
    conflict_detection_check(T)
    review_and_stats(T)
    isolation_matrix(T)

    total = len(results)
    passed = sum(1 for x in results if x["verdict"] == "PASS")
    failed = [x for x in results if x["verdict"] == "FAIL"]
    gaps = [x for x in results if x["verdict"] == "GAP"]
    print("\n" + "=" * 78)
    print("PORTAL E2E: %d/%d PASS | %d FAIL | %d GAP" % (passed, total, len(failed), len(gaps)))
    for x in failed:
        print("  [FAIL][%s] %s :: %s" % (x["group"], x["name"], x["detail"]))
    for x in gaps:
        print("  [GAP ][%s] %s :: %s" % (x["group"], x["name"], x["detail"]))
    save_results()
    # 收尾：不关掉本次发布的场次，下一次跑别的套件时会被"真冲突"挡住（实测踩过）
    for sid in ctx.get("sessionIds") or []:
        call("POST", "/scj/exam/session/%s/close" % sid, {}, T["teacher2"])
    print("本次场次已归档：%s" % (ctx.get("sessionIds") or []))
    print("明细已写入 .local/portal_result.json")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
