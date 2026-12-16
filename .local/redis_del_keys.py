"""Delete Redis keys matching a pattern (local 6380, db0).

Usage: python .local/redis_del_keys.py '<glob>'
Prints "count" then one key per line.
"""
import socket
import sys
import time

HOST, PORT = "127.0.0.1", 6380


def cmd(*args):
    parts = [str(a).encode("utf-8") for a in args]
    req = b"*" + str(len(parts)).encode() + b"\r\n"
    for p in parts:
        req += b"$" + str(len(p)).encode() + b"\r\n" + p + b"\r\n"
    s = socket.create_connection((HOST, PORT), 3)
    s.sendall(req)
    time.sleep(0.05)
    data = s.recv(65536)
    s.close()
    return data.decode("utf-8", "replace")


def main():
    pattern = sys.argv[1]
    raw = cmd("KEYS", pattern)
    keys = [
        line for line in raw.split("\r\n")
        if line.startswith("{") or line.startswith("scj:")
    ]
    for key in keys:
        cmd("DEL", key)
    print(len(keys))
    for key in keys:
        print(key)


if __name__ == "__main__":
    main()
