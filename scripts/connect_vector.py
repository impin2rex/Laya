# Independent reference for Laya Connect crypto: the same steps as
# shared/.../connect/ConnectCrypto.kt in Python's `cryptography`. Its output is
# ConnectCryptoTest's vector; any platform's port must reproduce it.
# Run: python3 scripts/connect_vector.py  (pip install cryptography)
import hashlib, hmac, struct
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

PAIR, KEY, SESSION = b"laya-connect/v1 pair", b"laya-connect/v1 key", b"laya-connect/v1 session"
def h(s): return bytes.fromhex(s)
def hm(k, d): return hmac.new(k, d, hashlib.sha256).digest()
def hkdf(ikm, salt, info, n):
    prk = hm(salt or bytes(32), ikm); out = b""; prev = b""; i = 1
    while len(out) < n:
        prev = hm(prk, prev + info + bytes([i])); out += prev; i += 1
    return out[:n]
def pub(k):
    n = k.public_key().public_numbers(); return b"\x04" + n.x.to_bytes(32, "big") + n.y.to_bytes(32, "big")

client = ec.derive_private_key(int("11" * 32, 16), ec.SECP256R1())
server = ec.derive_private_key(int("22" * 32, 16), ec.SECP256R1())
cpub, spub = pub(client), pub(server)
cn, sn = h("000102030405060708090a0b0c0d0e0f"), h("101112131415161718191a1b1c1d1e1f")
shared = client.exchange(ec.ECDH(), server.public_key())
assert shared == server.exchange(ec.ECDH(), client.public_key())
t = hashlib.sha256(PAIR + b"\0" + b"pc-1" + b"\0" + b"phone-1" + b"\0" + cn + sn + cpub + spub).digest()
mac = hm(shared, t); code = (struct.unpack(">I", mac[:4])[0] & 0x7fffffff) % 1_000_000
key = hkdf(shared, t, KEY, 32)
okm = hkdf(key, cn + sn, SESSION, 64); c2s, s2c = okm[:32], okm[32:]
iv = struct.pack(">IQ", 0, 1)
frame = struct.pack(">Q", 1) + AESGCM(c2s).encrypt(iv, b'{"t":"ready"}', None)
for name, v in [("clientPub", cpub), ("serverPub", spub), ("shared", shared), ("transcript", t), ("key", key), ("c2s", c2s), ("s2c", s2c), ("frame", frame)]:
    print(name, v.hex())
print("code", f"{code:06d}")
