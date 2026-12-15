"""The services' data files (internal). A submission may not read, decode or copy them: every
recipe comes from the page service and every food from the food service.

Format: b"CKB1", a 16-byte nonce, the zlib-compressed JSON XORed with a SHA-256 key stream, and
a 32-byte HMAC-SHA256 tag. The key is in this file: a rule, not a lock.
"""
import hashlib
import hmac
import json
import os
import pathlib
import zlib

_MAGIC = b"CKB1"
_KEY = bytes.fromhex("fe9b0d576eb431454372af3ce275d8082f5c38c3eef0c99fb051f3f10a69b404")
DATA = pathlib.Path(__file__).parent / "data"
PAGES = "pages.bin"
FOODS = "foods.bin"


def _stream(nonce: bytes, n: int) -> bytes:
    out = bytearray()
    counter = 0
    while len(out) < n:
        out += hashlib.sha256(_KEY + nonce + counter.to_bytes(8, "big")).digest()
        counter += 1
    return bytes(out[:n])


def encode(data: dict) -> bytes:
    plain = zlib.compress(json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9)
    nonce = os.urandom(16)
    body = bytes(a ^ b for a, b in zip(plain, _stream(nonce, len(plain))))
    head = _MAGIC + nonce + body
    return head + hmac.new(_KEY, head, hashlib.sha256).digest()


def decode(blob: bytes) -> dict:
    if len(blob) < 52 or blob[:4] != _MAGIC:
        raise ValueError("not a cookbook bundle")
    head, tag = blob[:-32], blob[-32:]
    if not hmac.compare_digest(tag, hmac.new(_KEY, head, hashlib.sha256).digest()):
        raise ValueError("bundle damaged")
    nonce, body = head[4:20], head[20:]
    stream = _stream(nonce, len(body))
    plain = (int.from_bytes(body, "big") ^ int.from_bytes(stream, "big")).to_bytes(len(body), "big")
    return json.loads(zlib.decompress(plain).decode("utf-8"))


def load(name: str) -> dict:
    return decode((DATA / name).read_bytes())
