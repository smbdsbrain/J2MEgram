"""Public or authenticated MTProxy catalogue over HTTP."""

import argparse
import base64
import json
import os
import re
import secrets
import sys
import time
from pathlib import Path
from threading import Lock
from urllib.parse import parse_qsl

from nacl.exceptions import CryptoError
from nacl.public import Box, PrivateKey, PublicKey


VERSION = b"MPP1\n"
MAX_CATALOGUE = 4096
CHALLENGE_SECONDS = 60
MAX_CHALLENGES = 256
MAX_CHALLENGES_PER_CLIENT = 16
HOST_LABEL = re.compile(r"[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")
HEX = re.compile(r"[a-fA-F0-9]+")


def host_name(value):
    if len(value) > 253 or not all(HOST_LABEL.fullmatch(label) for label in value.split(".")):
        raise ValueError("invalid host name")
    return value.lower()


def port_number(value):
    if not re.fullmatch(r"[0-9]{1,5}", value) or not 1 <= int(value) <= 65535:
        raise ValueError("invalid port")
    return int(value)


def endpoint_parts(endpoint):
    host, colon, port = endpoint.partition(":")
    if not colon:
        raise ValueError("expected host:port")
    return host_name(host), port_number(port)


def fixed_hex(value, size):
    if not isinstance(value, str) or len(value) != size * 2 or not HEX.fullmatch(value):
        raise ValueError("invalid key or client ID encoding")
    return bytes.fromhex(value)


def proxy_secret(value):
    if len(value) > 398:
        raise ValueError("MTProxy secret is too long")
    if len(value) % 2 == 0 and HEX.fullmatch(value):
        raw = bytes.fromhex(value)
    elif re.fullmatch(r"[a-zA-Z0-9+/_-]+={0,2}", value):
        unpadded = value.rstrip("=")
        raw = base64.b64decode(unpadded + "=" * (-len(unpadded) % 4),
                               altchars=b"-_", validate=True)
    else:
        raise ValueError("invalid MTProxy secret encoding")
    if len(raw) == 16 or (len(raw) == 17 and raw[0] == 0xDD):
        return raw.hex()
    if 18 <= len(raw) <= 199 and raw[0] == 0xEE and all(33 <= c <= 126 for c in raw[17:]):
        return raw.hex()
    raise ValueError("invalid MTProxy secret type")


def catalogue(lines):
    result = bytearray(VERSION)
    seen = set()
    for number, line in enumerate(lines, 1):
        link = line.strip()
        if not link:
            continue
        try:
            if not link.startswith("tg://proxy?") or len(link) > MAX_CATALOGUE:
                raise ValueError
            query = parse_qsl(link[len("tg://proxy?"):], strict_parsing=True, max_num_fields=3)
            parts = dict(query)
            if len(query) != 3 or set(parts) != {"server", "port", "secret"}:
                raise ValueError
            host = host_name(parts["server"])
            port = port_number(parts["port"])
            secret = proxy_secret(parts["secret"])
        except ValueError:
            raise ValueError(f"invalid MTProxy link on line {number}") from None
        if (host, port) in seen:
            raise ValueError(f"duplicate MTProxy address on line {number}")
        seen.add((host, port))
        result.extend(f"tg://proxy?server={host}&port={port}&secret={secret}\n".encode("ascii"))
        if len(result) > MAX_CATALOGUE:
            raise ValueError("catalogue exceeds 4096 bytes")
    return bytes(result)


def read_server_key(path):
    return PrivateKey(fixed_hex(path.read_text(encoding="ascii").strip(), 32))


def client_boxes(server_key, registrations):
    boxes = {}
    public_keys = {bytes(server_key.public_key)}
    for client_id, public_key in registrations:
        key_id = fixed_hex(client_id, 16)
        public_bytes = fixed_hex(public_key, 32)
        if key_id in boxes or public_bytes in public_keys:
            raise ValueError("duplicate client ID or key")
        try:
            boxes[key_id] = Box(server_key, PublicKey(public_bytes))
        except (ValueError, CryptoError):
            raise ValueError("invalid client public key") from None
        public_keys.add(public_bytes)
    return boxes


def read_registrations(path):
    class Pairs(list):
        pass

    records = json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=Pairs)
    if not isinstance(records, Pairs):
        raise ValueError("expected client ID to public key mapping")
    return records


def new_client(endpoint, server_public):
    host, port = endpoint_parts(endpoint)
    key = PrivateKey.generate()
    Box(key, PublicKey(server_public))  # Reject an invalid or low-order peer key.
    key_id = secrets.token_hex(16)
    profile = f"mpp1:{host}:{port}:{key_id}:{server_public.hex()}:{bytes(key).hex()}"
    return profile, {key_id: bytes(key.public_key).hex()}


def write_new(path, content):
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "w", encoding="ascii", newline="\n") as handle:
        handle.write(content + "\n")


class Provider:
    """One catalogue and one access policy for the lifetime of the process."""

    def __init__(self, body, boxes=None, clock=time.monotonic):
        self.body = body
        self.boxes = boxes
        self.clock = clock
        self.pending = {}
        self.lock = Lock()

    def __call__(self, environ, start_response):
        status, body, content_type = self.dispatch(environ)
        start_response(status, [
            ("Content-Type", content_type),
            ("Content-Length", str(len(body))),
            ("Cache-Control", "no-store"),
        ])
        return [body]

    def dispatch(self, environ):
        path = environ["PATH_INFO"]
        method = environ["REQUEST_METHOD"]
        if path not in ("/v1/challenge", "/v1/proxies") or environ.get("QUERY_STRING"):
            return error("404 Not Found")
        if self.boxes is None:
            if path != "/v1/proxies":
                return error("404 Not Found")
            if method != "GET":
                return error("405 Method Not Allowed")
            return "200 OK", self.body, "text/plain; charset=us-ascii"
        if method in ("GET", "HEAD"):
            return error("403 Forbidden")
        if method != "POST":
            return error("405 Method Not Allowed")
        length = 32 if path == "/v1/challenge" else 71
        if environ.get("CONTENT_LENGTH") != str(length):
            return error("400 Bad Request")
        request = environ["wsgi.input"].read(length)
        if len(request) != length:
            return error("400 Bad Request")
        key_id = request[:16]
        box = self.boxes.get(key_id)
        if box is None:
            return error("403 Forbidden")
        if path == "/v1/challenge":
            return self.challenge(key_id, box, request[16:])
        return self.prove(key_id, box, request[16:39], request[39:])

    def challenge(self, key_id, box, client_nonce):
        with self.lock:
            now = self.clock()
            expired = [key for key, (_, until) in self.pending.items() if now >= until]
            for key in expired:
                del self.pending[key]
            per_client = sum(key[0] == key_id for key in self.pending)
            if len(self.pending) >= MAX_CHALLENGES or per_client >= MAX_CHALLENGES_PER_CLIENT:
                return error("429 Too Many Requests")
            challenge = secrets.token_bytes(23)
            self.pending[key_id, challenge] = (client_nonce, now + CHALLENGE_SECONDS)
        return binary(challenge + box.encrypt(client_nonce, challenge + b"\x00").ciphertext)

    def prove(self, key_id, box, challenge, proof):
        key = (key_id, challenge)
        with self.lock:
            pending = self.pending.get(key)
        if pending is None or self.clock() >= pending[1]:
            return error("403 Forbidden")
        try:
            received = box.decrypt(proof, challenge + b"\x01")
        except CryptoError:
            return error("403 Forbidden")
        if not secrets.compare_digest(received, pending[0]):
            return error("403 Forbidden")
        with self.lock:
            if self.pending.get(key) is not pending or self.clock() >= pending[1]:
                return error("403 Forbidden")
            del self.pending[key]
        return binary(box.encrypt(self.body, challenge + b"\x02").ciphertext)


def error(status):
    return status, b"", "text/plain"


def binary(data):
    return "200 OK", data, "application/octet-stream"


def load_provider(args):
    with args.catalogue.open(encoding="utf-8-sig") as links:
        body = catalogue(links)
    if args.mode == "public":
        if args.private_key or args.clients:
            raise ValueError("public mode uses only a catalogue")
        return Provider(body)
    if not args.private_key or not args.clients:
        raise ValueError("private mode requires a server key and client list")
    boxes = client_boxes(read_server_key(args.private_key), read_registrations(args.clients))
    return Provider(body, boxes)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("check", "serve"):
        command = commands.add_parser(name)
        command.add_argument("--mode", choices=("public", "private"), required=True)
        command.add_argument("--catalogue", type=Path, required=True)
        command.add_argument("--private-key", type=Path)
        command.add_argument("--clients", type=Path)
        if name == "serve":
            command.add_argument("--bind", default="127.0.0.1")
            command.add_argument("--port", type=port_number, required=True)
    commands.add_parser("server-key").add_argument("--output", type=Path, required=True)
    commands.add_parser("server-public").add_argument("--private-key", type=Path, required=True)
    client = commands.add_parser("client-profile")
    for name in ("server-public", "profile", "registration"):
        client.add_argument("--" + name, type=Path, required=True)
    client.add_argument("--endpoint", required=True)
    args = parser.parse_args()

    try:
        if args.command == "server-key":
            write_new(args.output, bytes(PrivateKey.generate()).hex())
        elif args.command == "server-public":
            print(bytes(read_server_key(args.private_key).public_key).hex())
        elif args.command == "client-profile":
            public = fixed_hex(args.server_public.read_text(encoding="ascii").strip(), 32)
            profile, registration = new_client(args.endpoint, public)
            write_new(args.profile, profile)
            try:
                write_new(args.registration, json.dumps(registration, indent=2))
            except OSError:
                args.profile.unlink()
                raise
        else:
            app = load_provider(args)
            if args.command == "check":
                print("Provider configuration valid")
            else:
                from waitress import serve
                serve(app, host=args.bind, port=args.port, threads=4, connection_limit=32,
                      channel_timeout=10, cleanup_interval=5,
                      max_request_header_size=4096, max_request_body_size=256)
    except (OSError, ValueError, CryptoError, ImportError):
        # Parser errors and file contents can carry keys and proxy links.
        print("Provider command failed. Check configuration, dependency and file permissions.",
              file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
