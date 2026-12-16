# -*- coding: utf-8 -*-
"""无头浏览器实跑三端演示：登录 -> 逐页截图 -> 收集控制台/页面错误。"""
import json
import os
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://localhost:5180"
OUT = os.path.join(os.path.dirname(__file__), "demo_shots")
os.makedirs(OUT, exist_ok=True)

ACCOUNTS = {
    "teacher": ("teacher1", "Teacher@123"),
    "student": ("student1", "Student@123"),
    "admin": ("admin", "admin123"),
}

PAGES = {
    "teacher": [
        ("/index", "01-教师首页"),
        ("/scj/course", "02-课程管理"),
        ("/scj/problem", "03-题库管理"),
        ("/scj/activity", "04-作业考试"),
        ("/scj/activity-overview", "05-活动概览"),
        ("/scj/grade", "06-成绩管理"),
        ("/scj/submission", "07-提交记录"),
        ("/scj/review", "08-主观题评阅"),
        ("/scj/exam", "09-考试安排"),
        ("/scj/proctor", "10-监考台"),
    ],
    "student": [
        ("/index", "01-学生首页"),
        ("/scj/my-course", "02-我的班级"),
        ("/scj/my-activity", "03-我的练习"),
        ("/scj/my-grade", "04-我的成绩"),
        ("/scj/my-submission", "05-我的提交"),
    ],
    "admin": [
        ("/index", "01-管理首页"),
        ("/scj/application", "02-注册审核"),
        ("/scj/invite", "03-邀请码"),
        ("/scj/llm-model", "04-模型与额度"),
        ("/scj/activity-overview", "05-活动概览"),
        ("/scj/problem", "06-题库管理"),
    ],
}


def login(page, user, pwd):
    page.goto(BASE + "/login", wait_until="domcontentloaded")
    page.wait_for_selector('input[placeholder*="用户名"]', timeout=20000)
    page.fill('input[placeholder*="用户名"]', user)
    page.fill('input[placeholder*="密码"]', pwd)
    page.click('button:has-text("登")')
    page.wait_for_url("**/index", timeout=20000)
    page.wait_for_timeout(1500)


def main():
    roles = sys.argv[1:] or list(ACCOUNTS)
    report = {}
    with sync_playwright() as p:
        browser = p.chromium.launch(channel="msedge", headless=True)
        for role in roles:
            user, pwd = ACCOUNTS[role]
            ctx = browser.new_context(viewport={"width": 1440, "height": 900})
            page = ctx.new_page()
            errors = []
            page.on("pageerror", lambda e: errors.append("pageerror: %s" % e))
            page.on("console", lambda m: errors.append("console.%s: %s" % (m.type, m.text))
                    if m.type in ("error",) else None)
            login(page, user, pwd)
            shots = []
            for path, label in PAGES[role]:
                page.goto(BASE + path, wait_until="domcontentloaded")
                page.wait_for_timeout(4000 if role == "admin" else 2200)
                fn = os.path.join(OUT, "%s_%s.png" % (role, label))
                page.screenshot(path=fn, full_page=False)
                shots.append({"path": path, "label": label, "file": fn,
                              "title": page.title()})
                print("[SHOT] %s %s -> %s" % (role, path, os.path.basename(fn)))
            report[role] = {"shots": shots, "errors": errors[:40]}
            ctx.close()
        browser.close()
    rp = os.path.join(OUT, "report.json")
    old = {}
    if os.path.exists(rp):
        with open(rp, encoding="utf-8") as f:
            old = json.load(f)
    old.update(report)
    with open(rp, "w", encoding="utf-8") as f:
        json.dump(old, f, ensure_ascii=False, indent=2)
    total_err = sum(len(r["errors"]) for r in report.values())
    print("TOTAL_SHOTS=%d TOTAL_CONSOLE_ERRORS=%d" % (
        sum(len(r["shots"]) for r in report.values()), total_err))
    for role, r in report.items():
        for e in r["errors"]:
            print("[ERR] %s %s" % (role, e))


if __name__ == "__main__":
    main()