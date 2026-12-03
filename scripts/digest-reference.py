"""Independent v1 digest fixture generator; Python standard library only."""
import hashlib
import struct

def field(value):
    data = value.encode("utf-8")
    return struct.pack(">I", len(data)) + data

def fixture():
    payload = bytes.fromhex("06000000010000000161040000000131")
    return (
        field("everstate-journal-v1")
        + field("00000000-0000-0000-0000-000000000001")
        + field("installation") + field("one")
        + struct.pack(">q", 1)
        + field("00000000-0000-0000-0000-000000000002")
        + field("REGISTERED") + field("key")
        + struct.pack(">qII", 0, 123456, len(payload))
        + payload + bytes(32)
    )

if __name__ == "__main__":
    print(hashlib.sha256(fixture()).hexdigest())
