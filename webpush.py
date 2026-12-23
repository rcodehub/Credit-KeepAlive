"""Sends reminders to the Home Screen web app through the phone maker's push service (Web Push).

The message is encrypted here for that one phone (RFC 8291), so Apple only passes it on and can't read it.
Each request is signed with this server's own key (VAPID, RFC 8292).
"""
import base64
import json
import os
import time
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

# Push services of Safari, Chrome, Firefox and Edge. The browser tells us where to send, so anything else is
# refused: otherwise a made-up address could make this server send requests into the home network.
PUSH_HOSTS = ("push.apple.com", "googleapis.com", "push.services.mozilla.com", "notify.windows.com")


class Gone(Exception):
    """The phone removed the web app or turned its notifications off."""


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def unb64(text):
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def _raw(public):
    return public.public_bytes(serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint)


def _point(raw):
    return ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), raw)


def new_key():
    return b64(ec.generate_private_key(ec.SECP256R1()).private_numbers().private_value.to_bytes(32, "big"))


def load_key(text):
    return ec.derive_private_key(int.from_bytes(unb64(text), "big"), ec.SECP256R1())


def public_key(text):
    """What the browser needs to subscribe."""
    return b64(_raw(load_key(text).public_key()))


def clean_subscription(sub):
    """Check what a browser sent. Returns {endpoint, p256dh, auth}, or None if it isn't a usable subscription."""
    try:
        endpoint, keys = sub["endpoint"], sub["keys"]
        parts = urlsplit(endpoint)
        host = parts.hostname or ""
        if parts.scheme != "https" or parts.port not in (None, 443) or parts.username or len(endpoint) > 2000 \
                or not any(host == h or host.endswith("." + h) for h in PUSH_HOSTS):
            return None
        _point(unb64(keys["p256dh"]))
        if len(unb64(keys["auth"])) != 16:
            return None
        return {"endpoint": endpoint, "p256dh": keys["p256dh"], "auth": keys["auth"]}
    except (KeyError, TypeError, ValueError, AttributeError):
        return None


def encrypt(message, p256dh, auth, salt=None, sender=None):
    """RFC 8291 with one aes128gcm record. salt and sender are set only by the test against the RFC's example."""
    salt = salt or os.urandom(16)
    sender = sender or ec.generate_private_key(ec.SECP256R1())
    phone_raw, sender_raw = unb64(p256dh), _raw(sender.public_key())
    shared = sender.exchange(ec.ECDH(), _point(phone_raw))

    def derive(salt_, secret, info, size):
        return HKDF(algorithm=hashes.SHA256(), length=size, salt=salt_, info=info).derive(secret)

    secret = derive(unb64(auth), shared, b"WebPush: info\0" + phone_raw + sender_raw, 32)
    key = derive(salt, secret, b"Content-Encoding: aes128gcm\0", 16)
    nonce = derive(salt, secret, b"Content-Encoding: nonce\0", 12)
    body = AESGCM(key).encrypt(nonce, message + b"\x02", None)
    return salt + (4096).to_bytes(4, "big") + bytes([len(sender_raw)]) + sender_raw + body


def authorization(endpoint, private, contact):
    parts = urlsplit(endpoint)
    head = b64(json.dumps({"typ": "JWT", "alg": "ES256"}).encode())
    claims = b64(json.dumps({"aud": f"{parts.scheme}://{parts.netloc}", "exp": int(time.time()) + 12 * 3600, "sub": contact}).encode())
    signed = f"{head}.{claims}"
    r, s = decode_dss_signature(load_key(private).sign(signed.encode(), ec.ECDSA(hashes.SHA256())))
    return f"vapid t={signed}.{b64(r.to_bytes(32, 'big') + s.to_bytes(32, 'big'))}, k={public_key(private)}"


class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


_opener = build_opener(_NoRedirect)


def send(sub, message, private, contact, topic=None):
    """Hand one message to the push service. Raises Gone if the phone unsubscribed, OSError for anything else."""
    headers = {"Authorization": authorization(sub["endpoint"], private, contact), "Content-Encoding": "aes128gcm",
               "Content-Type": "application/octet-stream", "TTL": str(3 * 86400), "Urgency": "high"}
    if topic:
        headers["Topic"] = topic  # a newer reminder for the same card replaces one still waiting
    body = encrypt(json.dumps(message).encode(), sub["p256dh"], sub["auth"])
    try:
        with _opener.open(Request(sub["endpoint"], data=body, headers=headers, method="POST"), timeout=15):
            pass
    except HTTPError as err:
        if err.code in (404, 410):
            raise Gone() from err
        detail = err.read(200).decode("utf-8", "replace")
        raise OSError(f"the push service answered {err.code} {detail}") from err
