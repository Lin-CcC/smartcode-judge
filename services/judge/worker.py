#!/usr/bin/env python3
"""SCJ 评测 Worker（开发环境执行器）。

警告：本脚本直接在宿主机运行学生代码，只允许在受控开发/测试机使用。
生产环境必须替换为 go-judge / isolate 等隔离执行器（见 SDD 第 7 章）。

队列：Redis 列表 scj:judge:queue（正式评测）、scj:judge:selftest:queue（非计分自测，
学生运行样例与教师全量自测共用），BRPOP 多键阻塞消费
回调：正式评测 POST /scj/judge/callback，非计分自测 POST /scj/judge/selftest-callback，
请求头均为 X-SCJ-Judge-Token
依赖：Python 标准库（内置极简 RESP 客户端），无需 redis-py。
"""

from __future__ import annotations

import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
from pathlib import Path

REDIS_HOST = os.environ.get("SCJ_REDIS_HOST", "127.0.0.1")
REDIS_PORT = int(os.environ.get("SCJ_REDIS_PORT", "6380"))
QUEUE = os.environ.get("SCJ_JUDGE_QUEUE", "scj:judge:queue")
SELFTEST_QUEUE = os.environ.get("SCJ_JUDGE_SELFTEST_QUEUE", "scj:judge:selftest:queue")
HEARTBEAT_KEY = os.environ.get("SCJ_JUDGE_HEARTBEAT_KEY", "scj:judge:worker:heartbeat")
HEARTBEAT_INTERVAL = 10
HEARTBEAT_TTL = 30
STARTED_AT = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
CALLBACK_URL = os.environ.get("SCJ_JUDGE_CALLBACK", "http://127.0.0.1:18080/scj/judge/callback")
SELFTEST_CALLBACK_URL = os.environ.get(
    "SCJ_JUDGE_SELFTEST_CALLBACK", "http://127.0.0.1:18080/scj/judge/selftest-callback"
)
# 非计分自测统一回显落表自增 id；学生样例不再有独立的 runId 字段
SELF_RUN_ID_FIELDS = {"selftest": "selftestRunId"}
QUEUE_CALLBACKS = {SELFTEST_QUEUE: SELFTEST_CALLBACK_URL}
TOKEN = os.environ.get("SCJ_JUDGE_TOKEN", "dev-judge-token")
PYTHON_BIN = os.environ.get("SCJ_PYTHON", sys.executable or "python")
COMPILE_TIMEOUT = 20
OUTPUT_LIMIT_BYTES = 64 * 1024
MEMORY_ERROR_MARKERS = ("MemoryError", "OutOfMemoryError", "std::bad_alloc", "Cannot allocate memory")


def _encode_command(*parts: str) -> bytes:
    out = [f"*{len(parts)}\r\n".encode()]
    for part in parts:
        raw = part.encode()
        out.append(f"${len(raw)}\r\n".encode() + raw + b"\r\n")
    return b"".join(out)


class RedisList:
    def __init__(self, host: str, port: int):
        self.sock = socket.create_connection((host, port), timeout=10)
        self.file = self.sock.makefile("rb")

    def _readline(self) -> bytes:
        return self.file.readline().rstrip(b"\r\n")

    def _read_reply(self):
        line = self._readline()
        if not line:
            raise ConnectionError("Redis 连接已关闭")
        kind, payload = line[:1], line[1:]
        if kind == b"*":
            count = int(payload)
            if count < 0:
                return None
            return [self._read_reply() for _ in range(count)]
        if kind == b"$":
            length = int(payload)
            if length < 0:
                return None
            data = self.file.read(length)
            self.file.read(2)
            return data
        if kind == b"-":
            raise RuntimeError(payload.decode(errors="replace"))
        return payload

    def brpop(self, keys, timeout: int = 5):
        """BRPOP 多个队列，返回 (队列名, 内容)；长轮询所有键，避免空转。"""
        key_list = keys if isinstance(keys, (list, tuple)) else [keys]
        self.sock.sendall(_encode_command("BRPOP", *key_list, str(timeout)))
        reply = self._read_reply()
        if not reply:
            return None
        return reply[0].decode(), reply[1].decode()

    def setex(self, key: str, value: str, ttl: int) -> None:
        self.sock.sendall(_encode_command("SET", key, value, "EX", str(ttl)))
        self._read_reply()


def heartbeat_loop(stop_event: threading.Event) -> None:
    """独立线程写心跳：判题任务再长也不会把在线状态拖成过期。"""
    while not stop_event.is_set():
        try:
            client = RedisList(REDIS_HOST, REDIS_PORT)
            while not stop_event.is_set():
                body = {
                    "pid": os.getpid(),
                    "host": socket.gethostname(),
                    "startedAt": STARTED_AT,
                    "queues": [QUEUE, SELFTEST_QUEUE],
                    "ts": int(time.time() * 1000),
                }
                client.setex(HEARTBEAT_KEY, json.dumps(body, ensure_ascii=False), HEARTBEAT_TTL)
                stop_event.wait(HEARTBEAT_INTERVAL)
        except (ConnectionError, OSError) as exc:
            print(f"[judge] 心跳连接失败，5 秒后重试: {exc}", flush=True)
            stop_event.wait(5)


def normalize(text: str) -> str:
    return "\n".join(line.rstrip() for line in text.replace("\r\n", "\n").rstrip().split("\n"))


def build_source(language: str, source: str, workdir: Path):
    if language == "python":
        (workdir / "main.py").write_text(source, encoding="utf-8")
        return [PYTHON_BIN, str(workdir / "main.py")], None
    if language == "java":
        (workdir / "Main.java").write_text(source, encoding="utf-8")
        compile_proc = subprocess.run(
            ["javac", "-encoding", "UTF-8", "Main.java"],
            cwd=workdir, capture_output=True, text=True, timeout=COMPILE_TIMEOUT,
        )
        if compile_proc.returncode != 0:
            return None, (compile_proc.stdout or "") + (compile_proc.stderr or "")
        # 用 -cp 指向编译目录，使每个用例可以在独立 cwd 下运行（避免用例间写文件互相干扰）
        return ["java", "-Dfile.encoding=UTF-8", "-cp", str(workdir), "Main"], None
    if language in ("c", "cpp"):
        compiler = "gcc" if language == "c" else "g++"
        if shutil.which(compiler) is None:
            return None, f"本机未安装 {compiler}，无法编译 {language}；请使用已配置工具链的 Linux 评测节点"
        source_name = "main.c" if language == "c" else "main.cpp"
        (workdir / source_name).write_text(source, encoding="utf-8")
        std = "-std=c17" if language == "c" else "-std=c++17"
        compile_proc = subprocess.run(
            [compiler, "-O2", std, "-o", "main", source_name],
            cwd=workdir, capture_output=True, text=True, timeout=COMPILE_TIMEOUT,
        )
        if compile_proc.returncode != 0:
            return None, (compile_proc.stdout or "") + (compile_proc.stderr or "")
        return [str(workdir / "main")], None
    return None, f"暂不支持的语言：{language}"


def _limit_resources(memory_limit_mb: int, limit_address_space: bool):
    """POSIX 下尽力限制内存；Windows 无等价机制，返回 None。

    JVM 启动时会预留大段虚拟地址空间，对 Java 只限数据段会误杀，故调用方传入
    limit_address_space=False 跳过 RLIMIT_AS。
    """
    if os.name != "posix":
        return None

    def apply():
        import resource
        if limit_address_space and memory_limit_mb > 0:
            limit = memory_limit_mb * 1024 * 1024
            try:
                resource.setrlimit(resource.RLIMIT_AS, (limit, limit))
            except (ValueError, OSError):
                pass
        try:
            resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
        except (ValueError, OSError):
            pass

    return apply


_WIN_MEM_STRUCT = None
_WIN_MEM_API = None


def _win_memory_api():
    """惰性构造 PROCESS_MEMORY_COUNTERS，避免非 Windows 环境导入 ctypes.wintypes。"""
    global _WIN_MEM_STRUCT, _WIN_MEM_API
    if _WIN_MEM_API is None:
        import ctypes
        from ctypes import wintypes

        class Counters(ctypes.Structure):
            _fields_ = [
                ("cb", wintypes.DWORD),
                ("PageFaultCount", wintypes.DWORD),
                ("PeakWorkingSetSize", ctypes.c_size_t),
                ("WorkingSetSize", ctypes.c_size_t),
                ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
                ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                ("PagefileUsage", ctypes.c_size_t),
                ("PeakPagefileUsage", ctypes.c_size_t),
            ]

        psapi = ctypes.WinDLL("psapi", use_last_error=True)
        psapi.GetProcessMemoryInfo.argtypes = [
            ctypes.c_void_p, ctypes.POINTER(Counters), ctypes.c_uint32]
        psapi.GetProcessMemoryInfo.restype = ctypes.c_int
        _WIN_MEM_STRUCT, _WIN_MEM_API = Counters, psapi
    return _WIN_MEM_STRUCT, _WIN_MEM_API


class _PeakRssSampler(threading.Thread):
    """每 10ms 采一次子进程峰值内存：Windows 读 PeakWorkingSetSize，
    POSIX 读 /proc/<pid>/status 的 VmHWM。读数失败一律落 0，不影响判定。"""

    def __init__(self, pid: int):
        super().__init__(daemon=True)
        self.pid = pid
        self.peak_kb = 0
        self._stop_event = threading.Event()
        self._handle = self._open_handle()
        self._stopped = False

    def _open_handle(self):
        if os.name != "nt":
            return None
        import ctypes
        kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
        kernel32.OpenProcess.restype = ctypes.c_void_p
        kernel32.OpenProcess.argtypes = [ctypes.c_uint32, ctypes.c_int, ctypes.c_uint32]
        return kernel32.OpenProcess(0x1000 | 0x0010, False, self.pid) or None

    def _read_kb(self) -> int:
        try:
            if os.name == "nt":
                if not self._handle:
                    return 0
                import ctypes
                counters_cls, psapi = _win_memory_api()
                counters = counters_cls()
                counters.cb = ctypes.sizeof(counters_cls)
                if not psapi.GetProcessMemoryInfo(
                        ctypes.c_void_p(self._handle), ctypes.byref(counters), counters.cb):
                    return 0
                return int(counters.PeakWorkingSetSize // 1024)
            with open(f"/proc/{self.pid}/status", encoding="utf-8") as status:
                for line in status:
                    if line.startswith("VmHWM:"):
                        return int(line.split()[1])
        except (OSError, ValueError):
            return 0
        return 0

    def run(self):
        while not self._stop_event.is_set():
            kb = self._read_kb()
            if kb > self.peak_kb:
                self.peak_kb = kb
            self._stop_event.wait(0.01)

    def stop(self) -> int:
        if self._stopped:
            return self.peak_kb
        self._stopped = True
        self._stop_event.set()
        self.join(timeout=1)
        if self._handle:
            import ctypes
            kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
            kernel32.CloseHandle.argtypes = [ctypes.c_void_p]
            kernel32.CloseHandle(ctypes.c_void_p(self._handle))
        return self.peak_kb


def run_case(command, workdir: Path, stdin_text: str, expected: str, time_limit_ms: int,
             memory_limit_mb: int = 0, limit_address_space: bool = False, capture_output: bool = False):
    """capture_output=True 用于非计分自测（学生样例 / 教师全量）：把实际 stdout 一并带回；
    正式评测只带错误摘录，避免把输出当答案泄露给隐藏用例。"""
    case_dir = Path(tempfile.mkdtemp(prefix="case-", dir=str(workdir)))
    out_path = case_dir / "__stdout.txt"
    started = time.time()
    killed_for_output = False
    stdin_bytes = (stdin_text or "").encode("utf-8")
    with open(out_path, "wb") as out:
        proc = subprocess.Popen(
            command,
            cwd=case_dir,
            stdin=subprocess.PIPE,
            stdout=out,
            stderr=subprocess.STDOUT,
            preexec_fn=_limit_resources(memory_limit_mb, limit_address_space),
        )
        stop = False

        def watch_output():
            nonlocal killed_for_output
            while not stop:
                if proc.poll() is not None:
                    return
                try:
                    if out_path.stat().st_size > OUTPUT_LIMIT_BYTES:
                        killed_for_output = True
                        proc.kill()
                        return
                except OSError:
                    return
                time.sleep(0.05)

        watcher = threading.Thread(target=watch_output, daemon=True)
        watcher.start()
        sampler = _PeakRssSampler(proc.pid)
        sampler.start()
        timed_out = False
        try:
            proc.communicate(input=stdin_bytes, timeout=max(time_limit_ms, 100) / 1000.0)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.communicate()
            timed_out = True
        finally:
            stop = True
            watcher.join(timeout=1)
            memory_kb = sampler.stop()

    if timed_out:
        return "TLE", int((time.time() - started) * 1000), memory_kb, "超过时间限制"

    elapsed = int((time.time() - started) * 1000)
    raw = out_path.read_bytes()[:OUTPUT_LIMIT_BYTES + 1]
    text = raw.decode("utf-8", errors="replace")
    if killed_for_output or len(raw) > OUTPUT_LIMIT_BYTES:
        return "OLE", elapsed, memory_kb, "输出超过 64KB 限制"
    if proc.returncode != 0:
        if any(marker in text for marker in MEMORY_ERROR_MARKERS):
            return "MLE", elapsed, memory_kb, text[:200]
        return "RE", elapsed, memory_kb, text[:200]
    if normalize(text) != normalize(expected or ""):
        if capture_output:
            return "WA", elapsed, memory_kb, text[:1000]
        return "WA", elapsed, memory_kb, f"实际输出: {text[:200]}"
    return "AC", elapsed, memory_kb, (text[:1000] if capture_output else "")


def stamp_self_run(result: dict, payload: dict) -> dict:
    """自测回显 kind 与 runId；正式评测的载荷不带这两键，回调体保持原样。"""
    field = SELF_RUN_ID_FIELDS.get(payload.get("kind"))
    if field:
        result["kind"] = payload["kind"]
        result[field] = payload.get(field)
    return result


def execute(payload: dict) -> dict:
    submission_id = payload.get("submissionId")
    is_self_run = payload.get("kind") in SELF_RUN_ID_FIELDS
    language = payload.get("language", "")
    source = payload.get("sourceCode", "")
    time_limit_ms = int(payload.get("timeLimitMs") or 1000)
    memory_limit_mb = int(payload.get("memoryLimitMb") or 0)
    cases = payload.get("cases") or []

    workdir = Path(tempfile.mkdtemp(prefix="scj-judge-"))
    try:
        try:
            command, compile_error = build_source(language, source, workdir)
        except subprocess.TimeoutExpired:
            command, compile_error = None, "编译超时"
        except FileNotFoundError as exc:
            command, compile_error = None, f"工具链缺失：{exc}"
        if command is None:
            result = {
                "submissionId": submission_id,
                "verdict": "CE",
                "compileOutput": compile_error,
                "cases": [
                    {"caseId": item.get("id"), "verdict": "CE", "timeMs": 0, "memoryKb": 0, "output": ""}
                    for item in cases
                ],
            }
            if is_self_run:
                return stamp_self_run(result, payload)
            return result

        results = []
        worst = "AC"
        rank = {"AC": 0, "PE": 1, "WA": 2, "OLE": 3, "MLE": 4, "TLE": 5, "RE": 6, "CE": 7, "SE": 8}
        for item in cases:
            verdict, elapsed, memory, detail = run_case(
                command, workdir, item.get("input") or "", item.get("expected") or "", time_limit_ms,
                memory_limit_mb, language in ("python", "c", "cpp"), is_self_run
            )
            if rank[verdict] > rank[worst]:
                worst = verdict
            results.append({
                "caseId": item.get("id"),
                "verdict": verdict,
                "timeMs": elapsed,
                "memoryKb": memory,
                "output": detail,
            })
        result = {
            "submissionId": submission_id,
            "verdict": worst,
            "compileOutput": "",
            "cases": results,
        }
        return stamp_self_run(result, payload)
    finally:
        shutil.rmtree(workdir, ignore_errors=True)


def send_callback(result: dict, url: str = CALLBACK_URL) -> None:
    data = json.dumps(result, ensure_ascii=False).encode()
    request = urllib.request.Request(
        url,
        data=data,
        headers={"Content-Type": "application/json", "X-SCJ-Judge-Token": TOKEN},
        method="POST",
    )
    for attempt in range(1, 4):
        try:
            with urllib.request.urlopen(request, timeout=10) as response:
                if response.status == 200:
                    return
        except urllib.error.URLError as exc:
            print(f"[judge] 回调失败({attempt}/3): {exc}", flush=True)
            time.sleep(2)
    label = result.get("selftestRunId") or result.get("submissionId")
    print(f"[judge] 放弃回调 {label}", flush=True)


def main() -> None:
    if "--test-memory" in sys.argv:
        # 内存读数自检：分配 48MB 的子进程必须报出四万 KB 以上，
        # 寻常小程序也必须报出非零，防止 memoryKb 再次退化成常量 0。
        alloc = {
            "language": "python",
            "sourceCode": "data = bytearray(48 * 1024 * 1024)\nimport time\ntime.sleep(0.3)\nprint(len(data))\n",
            "timeLimitMs": 5000,
            "cases": [{"id": 1, "input": "", "expected": "50331648\n"}],
        }
        tiny = {
            "language": "python",
            "sourceCode": "import time\ntime.sleep(0.1)\nprint(1)\n",
            "timeLimitMs": 5000,
            "cases": [{"id": 2, "input": "", "expected": "1\n"}],
        }
        big_result = execute(alloc)
        tiny_result = execute(tiny)
        big_kb = big_result["cases"][0]["memoryKb"]
        tiny_kb = tiny_result["cases"][0]["memoryKb"]
        ok = (big_result["verdict"] == "AC" and tiny_result["verdict"] == "AC"
              and big_kb >= 40000 and tiny_kb > 0)
        print(f"[judge] memory self-check: big={big_kb}KB tiny={tiny_kb}KB -> {'PASS' if ok else 'FAIL'}",
              flush=True)
        sys.exit(0 if ok else 1)

    if "--test" in sys.argv:
        sample = {
            "submissionId": 0,
            "language": "python",
            "sourceCode": "a, b = map(int, input().split())\nprint(a + b)\n",
            "timeLimitMs": 1000,
            "cases": [{"id": 1, "input": "1 2\n", "expected": "3\n", "score": 100}],
        }
        print(json.dumps(execute(sample), ensure_ascii=False, indent=2))
        return

    if "--test-selftest" in sys.argv:
        # 自测（学生样例与教师全量）走同一个 execute()，只认 kind/selftestRunId；
        # 这条命令不连 Redis，用来确认回显字段没被正式评测路径固化成 submissionId。
        selftest = {
            "kind": "selftest",
            "selftestRunId": 42,
            "language": "python",
            "sourceCode": "a, b = map(int, input().split())\nprint(a + b)\n",
            "timeLimitMs": 1000,
            "cases": [{"id": 7, "input": "5 6\n", "expected": "11\n"}],
        }
        print(json.dumps(execute(selftest), ensure_ascii=False, indent=2))
        return

    print(f"[judge] 连接 Redis {REDIS_HOST}:{REDIS_PORT} 队列 {QUEUE} / {SELFTEST_QUEUE}", flush=True)
    stop_event = threading.Event()
    heartbeat = threading.Thread(target=heartbeat_loop, args=(stop_event,), daemon=True)
    heartbeat.start()
    while True:
        try:
            client = RedisList(REDIS_HOST, REDIS_PORT)
            while True:
                popped = client.brpop([QUEUE, SELFTEST_QUEUE])
                if not popped:
                    continue
                queue_name, raw = popped
                try:
                    payload = json.loads(raw)
                    kind = payload.get("kind") if queue_name in QUEUE_CALLBACKS else None
                    field = SELF_RUN_ID_FIELDS.get(kind)
                    label = (payload.get(field) if field else None) or payload.get("submissionId")
                    action = {"selftest": "非计分自测"}.get(kind, "评测")
                    print(f"[judge] 开始{action} {label}", flush=True)
                    result = execute(payload)
                    send_callback(result, QUEUE_CALLBACKS.get(queue_name, CALLBACK_URL))
                    print(f"[judge] 完成 {label} verdict={result['verdict']}", flush=True)
                except Exception as exc:  # noqa: BLE001
                    print(f"[judge] 处理失败: {exc}", flush=True)
        except (ConnectionError, OSError) as exc:
            print(f"[judge] Redis 断开，5 秒后重连: {exc}", flush=True)
            time.sleep(5)


if __name__ == "__main__":
    main()
