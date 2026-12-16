# -*- coding: utf-8 -*-
"""学生端真实提交判分演示：打开练习工作台 -> 运行样例 -> 提交评测 -> 截图判定。"""
import os
import sys

from playwright.sync_api import sync_playwright

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE = "http://localhost:5180"
OUT = os.path.join(os.path.dirname(__file__), "demo_shots")
os.makedirs(OUT, exist_ok=True)
AC_CODE = "a, b = map(int, input().split())\nprint(a + b)\n"


def main():
    with sync_playwright() as p:
        browser = p.chromium.launch(channel="msedge", headless=True)
        ctx = browser.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        errs = []
        page.on("pageerror", lambda e: errs.append(str(e)))
        page.goto(BASE + "/login", wait_until="domcontentloaded")
        page.wait_for_selector('input[placeholder*="用户名"]', timeout=20000)
        page.fill('input[placeholder*="用户名"]', "student1")
        page.fill('input[placeholder*="密码"]', "Student@123")
        page.click('button:has-text("登")')
        page.wait_for_url("**/index", timeout=20000)

        page.goto(BASE + "/scj/my-activity", wait_until="domcontentloaded")
        page.wait_for_timeout(2000)
        page.screenshot(path=os.path.join(OUT, "student_live_01_我的练习.png"))

        row = page.locator("tr", has_text="演示-A+B 实时判分").first
        row.locator("button").first.click()
        page.wait_for_selector(".scj-ws .ws-item", timeout=20000)
        page.wait_for_timeout(1500)
        page.screenshot(path=os.path.join(OUT, "student_live_02_作答工作台.png"))

        page.fill(".ws-code textarea", AC_CODE)
        page.click('button:has-text("运行样例")')
        page.wait_for_selector(".ws-compile", timeout=30000)
        page.wait_for_timeout(1200)
        page.screenshot(path=os.path.join(OUT, "student_live_03_运行样例.png"))
        sample_txt = page.locator(".ws-compile").first.inner_text()
        print("SAMPLE_BLOCK:", sample_txt.replace("\n", " ")[:160])

        page.click('button:has-text("提交评测")')
        page.wait_for_selector(".ws-editor-bar .el-tag", timeout=40000)
        page.wait_for_timeout(2500)
        page.screenshot(path=os.path.join(OUT, "student_live_04_提交判定.png"))
        bar = page.locator(".ws-editor-bar").inner_text()
        print("RESULT_BAR:", bar.replace("\n", " ")[:200])
        left = page.locator(".ws-left").inner_text()
        print("LEFT_ITEMS:", left.replace("\n", " ")[:200])
        print("PAGE_ERRORS:", errs[:10])
        ctx.close()
        browser.close()


if __name__ == "__main__":
    main()