import json
import os
import re
import subprocess
import sys

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
cfg = open("apps/api/ruoyi-admin/src/main/resources/application-dev.yml", encoding="utf-8").read()
pwd = re.search(r"username: root\s*\n\s*password: (\S+)", cfg).group(1)
plan = json.load(open(".local/rename_restore_plan.json", encoding="utf-8"))
MY = r"D:\mysql\mysql-8.0.42-winx64\bin\mysql.exe"


def q(sql):
    env = dict(os.environ)
    env["MYSQL_PWD"] = pwd
    p = subprocess.run(
        [MY, "-h", "127.0.0.1", "-P", "3307", "-u", "root", "--default-character-set=utf8mb4",
         "-N", "-B", "-e", sql, "ry-vue"],
        capture_output=True, env=env, text=True,
        encoding="utf-8", errors="replace")
    if p.returncode != 0:
        raise SystemExit("query failed: " + p.stderr[:300])
    return p.stdout.rstrip("\n")


by_id = {}
for line in q("SELECT id, title, update_time FROM scj_problem WHERE id IN (%s)"
              % ",".join(str(p["id"]) for p in plan)).splitlines():
    a, b, c = line.split("\t")
    by_id[int(a)] = (b, c)

bad = []
for p in plan:
    got = by_id.get(p["id"])
    if got != (p["title"], p["update_time"]):
        bad.append((p["id"], p["title"], p["update_time"], got))

print("assert restored==plan:", "PASS" if not bad else "FAIL")
for row in bad:
    print("  MISMATCH", row)
print("rows compared:", len(plan), "rows read back:", len(by_id))
print("still_legacy:", q("SELECT COUNT(*) FROM scj_problem WHERE title LIKE 'LNGE legacy %'"))
print("total_problems:", q("SELECT COUNT(*) FROM scj_problem"))
print("A+B titled problems:", q("SELECT COUNT(*) FROM scj_problem WHERE title LIKE 'A+B%'"))
print("updated_today_others:", q(
    "SELECT COUNT(*) FROM scj_problem WHERE update_time >= '2026-10-30 12:32:00' "
    "AND id NOT IN (%s)" % ",".join(str(p["id"]) for p in plan)))
