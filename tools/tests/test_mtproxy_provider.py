import importlib.util
import io
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

if importlib.util.find_spec("nacl") is None:
    raise unittest.SkipTest("install tools/mtproxy-provider/requirements.txt")

from nacl.public import Box, PrivateKey


spec = importlib.util.spec_from_file_location(
    "mtproxy_provider", Path(__file__).resolve().parents[1] / "mtproxy-provider/provider.py"
)
provider = importlib.util.module_from_spec(spec)
spec.loader.exec_module(provider)


def link(host):
    return f"tg://proxy?server={host}&port=27468&secret={'12' * 16}"


class ProviderTest(unittest.TestCase):
    def setUp(self):
        self.server = PrivateKey(bytes(range(1, 33)))
        self.client = PrivateKey(bytes(range(101, 133)))
        self.client_id = bytes(range(16))
        self.box = Box(self.client, self.server.public_key)
        self.now = 100
        self.catalogue = provider.catalogue([link("relay.example")])
        self.app = provider.Provider(
            self.catalogue, {self.client_id: Box(self.server, self.client.public_key)},
            clock=lambda: self.now,
        )

    def request(self, path, body=None, app=None):
        headers = []
        environ = {
            "PATH_INFO": path,
            "REQUEST_METHOD": "GET" if body is None else "POST",
            "CONTENT_LENGTH": "" if body is None else str(len(body)),
            "wsgi.input": io.BytesIO(body or b""),
        }
        reply = b"".join((app or self.app)(environ, lambda *args: headers.extend(args)))
        self.assertIn(("Cache-Control", "no-store"), headers[1])
        return int(headers[0][:3]), reply

    def proof(self, nonce):
        status, reply = self.request("/v1/challenge", self.client_id + nonce)
        self.assertEqual(status, 200)
        challenge = reply[:23]
        self.assertEqual(self.box.decrypt(reply[23:], challenge + b"\x00"), nonce)
        message = self.client_id + challenge + self.box.encrypt(nonce, challenge + b"\x01").ciphertext
        return challenge, message

    def test_public_catalogue_limits(self):
        large = [link(f"relay{i}.example") for i in range(12)]
        body = provider.catalogue(large)
        self.assertEqual(body.count(b"tg://proxy"), 12)
        self.assertEqual(self.request("/v1/proxies", app=provider.Provider(body)), (200, body))
        self.assertEqual(provider.catalogue([""]), b"MPP1\n")
        with self.assertRaises(ValueError):
            provider.catalogue([link("relay.example"), link("Relay.example")])
        with self.assertRaises(ValueError):
            provider.catalogue([link(f"relay{i}.example") for i in range(100)])

    def test_private_denials(self):
        self.assertEqual(self.request("/v1/proxies"), (403, b""))
        self.assertEqual(self.request("/v1/challenge", b"\xff" * 32), (403, b""))
        self.assertEqual(self.request("/v1/challenge", b"\x00"), (400, b""))
        revoked = provider.Provider(self.catalogue, {})
        self.assertEqual(self.request("/v1/challenge", self.client_id + bytes(16), revoked), (403, b""))

    def test_authenticate_once(self):
        nonce = bytes(range(16, 32))
        challenge, proof = self.proof(nonce)
        wrong_box = Box(PrivateKey.generate(), self.server.public_key)
        wrong_proof = proof[:39] + wrong_box.encrypt(nonce, challenge + b"\x01").ciphertext
        self.assertEqual(self.request("/v1/proxies", wrong_proof), (403, b""))
        with ThreadPoolExecutor(max_workers=2) as workers:
            replies = list(workers.map(lambda _: self.request("/v1/proxies", proof), range(2)))
        self.assertEqual(sorted(status for status, _ in replies), [200, 403])
        reply = next(body for status, body in replies if status == 200)
        self.assertEqual(self.box.decrypt(reply, challenge + b"\x02"), self.catalogue)
        self.assertNotIn(b"tg://proxy", reply)

    def test_expired_challenge(self):
        _, proof = self.proof(bytes(16))
        self.now += provider.CHALLENGE_SECONDS
        self.assertEqual(self.request("/v1/proxies", proof), (403, b""))


if __name__ == "__main__":
    unittest.main()
