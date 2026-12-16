# -*- coding: utf-8 -*-
"""Minimal Redis CLI helper: SCAN a pattern and optionally DEL matches (dev Redis, no auth)."""
import socket
import sys


def encode(*parts):
    out = [("*%d\r\n" % len(parts)).encode()]
    for p in parts:
        b = str(p).encode()
        out.append(("$%d\r\n" % len(b)).encode() + b + b"\r\n")
    return b"".join(out)


class Resp:
    def __init__(self, host="127.0.0.1", port=6380):
        self.s = socket.create_connection((host, port), timeout=10)
        self.buf = b""

    def _line(self):
        while b"\r\n" not in self.buf:
            self.buf += self.s.recv(65536)
        line, self.buf = self.buf.split(b"\r\n", 1)
        return line

    def _read(self):
        line = self._line()
        t, rest = line[:1], line[1:]
        if t == b"+":
            return rest.decode()
        if t == b"-":
            raise RuntimeError(rest.decode())
        if t == b":":
            return int(rest)
        if t == b"$":
            n = int(rest)
            if n == -1:
                return None
            while len(self.buf) < n + 2:
                self.buf += self.s.recv(65536)
            data, self.buf = self.buf[:n], self.buf[n + 2:]
            return data.decode()
        if t == b"*":
            return [self._read() for _ in range(int(rest))]
        raise RuntimeError("bad reply: %r" % line)

    def cmd(self, *parts):
        self.s.sendall(encode(*parts))
        return self._read()


def main():
    pattern = sys.argv[1]
    delete = "--del" in sys.argv[2:]
    r = Resp()
    cursor = "0"
    keys = []
    while True:
        cursor, batch = r.cmd("SCAN", cursor, "MATCH", pattern, "COUNT", "500")
        keys += batch or []
        if cursor == "0":
            break
    for k in sorted(set(keys)):
        print(k)
    if delete and keys:
        print("deleted:", r.cmd("DEL", *sorted(set(keys))))


if __name__ == "__main__":
    main()
