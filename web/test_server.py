"""Prüft den Helfer mit einem nachgestellten Fernseher.  Aufruf: python -m unittest test_server"""
import contextlib
import http.client
import io
import json
import pathlib
import os
import re
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from unittest import mock

import server
import zertifikat

posts, mode = [], {"ecp": "enabled"}


class FakeTv(BaseHTTPRequestHandler):
    def do_GET(self):
        body = {
            "/query/device-info": f"<vendor-name>SHARP</vendor-name><power-mode>PowerOn</power-mode><ecp-setting-mode>{mode['ecp']}</ecp-setting-mode>",
            "/query/media-player": '<player state="pause" error="false"></player>',
            "/query/active-app": '<active-app><app id="12" type="appl">Netflix &amp; Co</app></active-app>',
        }.get(self.path, "").encode()
        self.send_response(200 if body else 404)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        posts.append(self.path)
        self.send_response(200 if mode["ecp"] == "enabled" else 403)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, *args):
        pass


class HelperTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tv = ThreadingHTTPServer(("127.0.0.1", 0), FakeTv)
        cls.web = server.Server(("127.0.0.1", 0), server.Handler)
        for s in (cls.tv, cls.web):
            threading.Thread(target=s.serve_forever, daemon=True).start()
        server.TV_PORT = cls.tv.server_port
        cls.dir = tempfile.TemporaryDirectory()
        cls.known, server.KNOWN = server.KNOWN, pathlib.Path(cls.dir.name) / "known.json"
        cls.is_home_ip = staticmethod(server.is_home_ip)
        server.is_home_ip = lambda t: t == "127.0.0.1" or cls.is_home_ip(t)

    @classmethod
    def tearDownClass(cls):
        server.is_home_ip, server.KNOWN = cls.is_home_ip, cls.known
        cls.dir.cleanup()
        for s in (cls.tv, cls.web):
            s.shutdown()
            s.server_close()

    def setUp(self):
        posts.clear()
        server.KNOWN.unlink(missing_ok=True)
        mode["ecp"] = "enabled"

    def ask(self, path, body=None, headers=None):
        c = http.client.HTTPConnection("127.0.0.1", self.web.server_port, timeout=10)
        try:
            c.request("POST" if body is not None else "GET", path, json.dumps(body) if body is not None else None, headers if headers is not None else {"X-Remote-TV": "1"})
            r = c.getresponse()
            return r.status, r.read()
        finally:
            c.close()

    def test_status(self):
        code, body = self.ask("/api/tv?ip=127.0.0.1")
        data = json.loads(body)
        self.assertEqual((code, data["name"], data["app"]["name"], data["play"]), (200, "Sharp Roku TV", "Netflix & Co", "pause"))
        mode["ecp"] = "limited"
        self.assertFalse(json.loads(self.ask("/api/tv?ip=127.0.0.1")[1])["controllable"])

    @unittest.skipUnless(shutil.which("openssl"), "openssl fehlt")
    def test_https(self):
        self.assertEqual(self.ask("/zertifikat")[0], 404)
        names = {n: pathlib.Path(self.dir.name) / n for n in ("CA", "CERT", "KEY")}
        with mock.patch.multiple(server, **names), mock.patch.multiple(zertifikat, **names):
            zertifikat.create("127.0.0.1", "raspi.local")
            code, ca = self.ask("/zertifikat")
            self.assertEqual((code, ca), (200, names["CA"].read_bytes()))
            web = server.secure_server(("127.0.0.1", 0))
        threading.Thread(target=web.serve_forever, daemon=True).start()
        context = ssl.create_default_context(cadata=ca)
        # Eine Verbindung, die nichts sagt, darf die anderen nicht aufhalten.
        with socket.create_connection(web.server_address), context.wrap_socket(
                socket.create_connection(web.server_address, timeout=5), server_hostname="127.0.0.1") as c:
            c.sendall(b"GET /sw.js HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
            r = http.client.HTTPResponse(c)
            r.begin()
            self.assertEqual((r.status, r.read()), (200, (server.HERE / "sw.js").read_bytes()))
        web.shutdown()
        web.server_close()

    def test_send(self):
        for command in ("keypress/Home", "launch/tvinput.hdmi1", "keypress/Lit_%C3%BC", "keypress/Lit_'"):
            self.assertEqual(self.ask("/api/send", {"ip": "127.0.0.1", "command": command})[0], 200, command)
        self.assertEqual(posts, ["/keypress/Home", "/launch/tvinput.hdmi1", "/keypress/Lit_%C3%BC", "/keypress/Lit_'"])
        mode["ecp"] = "limited"
        self.assertEqual(self.ask("/api/send", {"ip": "127.0.0.1", "command": "keypress/Home"})[0], 403)

    def test_rejects_bad_input(self):
        for body in ({"ip": "8.8.8.8", "command": "keypress/Home"}, {"ip": "127.0.0.1", "command": "install/1"},
                     {"ip": "127.0.0.1", "command": "keypress/../launch/1"}, {"ip": "127.0.0.1", "command": "keypress/Home\n"},
                     {"ip": "127.0.0.1", "command": 5}, {"ip": "127.0.0.1"}, [], {"ip": None, "command": "keypress/Home"}):
            self.assertEqual(self.ask("/api/send", body)[0], 400, body)
        self.assertEqual(self.ask("/api/icon?ip=127.0.0.1&id=../x")[0], 400)
        self.assertEqual(self.ask("/api/tv")[0], 400)
        self.assertEqual(self.ask("/api/wake", {"mac": "zz"})[0], 400)
        self.assertEqual(posts, [])

    def test_rejects_other_sites(self):
        body = {"ip": "127.0.0.1", "command": "keypress/Home"}
        self.assertEqual(self.ask("/api/send", body, {})[0], 403)
        self.assertEqual(self.ask("/api/send", body, {"X-Remote-TV": "1", "Host": "evil.example.com"})[0], 403)
        self.assertEqual(self.ask("/api/tv?ip=127.0.0.1", headers={"Host": "evil.example.com"})[0], 403)
        self.assertEqual(posts, [])

    def test_files(self):
        for path in server.FILES:
            code, body = self.ask(path)
            self.assertTrue(code == 200 and body, path)
        for path in ("/server.py", "/../server.py", "/%2e%2e/server.py"):
            self.assertEqual(self.ask(path)[0], 404, path)

    def test_retries_only_timeouts(self):
        xml = (b"<vendor-name>SHARP</vendor-name>", "text/xml")
        for error in (TimeoutError(),):
            with mock.patch.object(server, "tv_request", side_effect=[error, xml]):
                self.assertEqual(server.tv_info("192.168.0.82")["name"], "Sharp Roku TV")
        with mock.patch.object(server, "tv_request", side_effect=ConnectionRefusedError()) as request:
            self.assertRaises(OSError, server.tv_info, "192.168.0.82")
            self.assertEqual(request.call_count, 1)

    def test_broken_device_does_not_stop_search(self):
        answers = [(b"HTTP/1.1 200 OK roku", ("192.168.0.5", 1900)), (b"HTTP/1.1 200 OK roku", ("192.168.0.6", 1900)), (b"HTTP/1.1 200 OK roku", ("192.168.0.82", 1900))]

        def receive(*args):
            if answers:
                return answers.pop()
            raise BlockingIOError

        def request(ip, path):
            if ip == "192.168.0.6":
                raise OSError
            return (b"\xff" if ip == "192.168.0.5" else b"<vendor-name>SHARP</vendor-name>"), "text/xml"

        with mock.patch.object(server.socket, "socket") as sock, mock.patch.object(server, "tv_request", request):
            sock.return_value.recvfrom.side_effect = receive
            self.assertEqual([t["ip"] for t in server.discover()], ["192.168.0.82"])

    def test_search_ends_soon_after_first_answer(self):
        answers = [(b"HTTP/1.1 200 OK roku", ("192.168.0.82", 1900))]
        with mock.patch.object(server.socket, "socket") as sock, mock.patch.object(server, "tv_info", lambda ip: {"mac": "", "ip": ip}):
            sock.return_value.recvfrom.side_effect = lambda *a: answers.pop() if answers else (_ for _ in ()).throw(BlockingIOError())
            start = time.monotonic()
            self.assertEqual([t["ip"] for t in server.discover()], ["192.168.0.82"])
            self.assertLess(time.monotonic() - start, 1)

    def test_switched_off_tv_is_still_listed(self):
        xml = b"<vendor-name>SHARP</vendor-name><wifi-mac>02:00:00:00:00:01</wifi-mac><power-mode>PowerOn</power-mode>"
        with mock.patch.object(server, "tv_request", return_value=(xml, "text/xml")):
            server.tv_info("192.168.0.82")
            server.tv_info("192.168.0.83")  # neue Adresse vom Router
        with mock.patch.object(server.socket, "socket") as sock:
            sock.return_value.recvfrom.side_effect = BlockingIOError
            tvs = server.discover()
        self.assertEqual([(t["ip"], t["name"], t["on"], t["asleep"]) for t in tvs], [("192.168.0.83", "Sharp Roku TV", False, True)])
        server.KNOWN.write_text("kaputt", "utf-8")
        self.assertEqual(server.known_tvs(), {})

    def test_hostile_tv_is_contained(self):
        """Ein falscher Fernseher im WLAN darf weder umleiten noch den Helfer blockieren oder ihm Skripte unterschieben."""
        inner = []
        svg = b"<svg/>"

        class Hostile(FakeTv):
            def do_GET(self):
                inner.append(self.path)
                if self.path == "/query/slow":
                    self.send_response(200)
                    self.end_headers()
                    for _ in range(40):
                        self.wfile.write(b"x")
                        time.sleep(0.1)
                    return
                redirect = self.path in ("/query/icon/redirect", "/keypress/Home")
                body = svg if "icon" in self.path else b"<vendor-name " * 200_000
                self.send_response(302 if redirect else 200)
                self.send_header("Location", "/intern")
                self.send_header("Content-Type", "image/svg+xml")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            do_POST = do_GET

        tv = server.Server(("127.0.0.1", 0), Hostile)
        threading.Thread(target=tv.serve_forever, daemon=True).start()
        try:
            with mock.patch.object(server, "TV_PORT", tv.server_port), mock.patch.object(server, "DEADLINE", 0.5):
                self.assertEqual(self.ask("/api/icon?ip=127.0.0.1&id=redirect")[0], 502)
                self.assertEqual(self.ask("/api/send", {"ip": "127.0.0.1", "command": "keypress/Home"})[0], 502)
                self.assertNotIn("/intern", inner)
                self.assertEqual(self.ask("/api/icon?ip=127.0.0.1&id=svg")[0], 400)
                start = time.monotonic()
                self.assertEqual(self.ask("/api/tv?ip=127.0.0.1")[0], 504)
                self.assertRaises(OSError, server.tv_request, "127.0.0.1", "query/slow")
                self.assertLess(time.monotonic() - start, 3)
        finally:
            tv.shutdown()
            tv.server_close()
        start = time.monotonic()
        server.tag("<vendor-name " * 5000, "vendor-name")
        self.assertLess(time.monotonic() - start, 0.5)

    def test_known_tvs_are_limited_and_valid(self):
        def seen(mac):
            with mock.patch.object(server, "tv_request", return_value=(f"<vendor-name>{'x' * 999}</vendor-name><wifi-mac>{mac}</wifi-mac>".encode(), "text/xml")):
                return server.tv_info("192.168.0.82")
        self.assertEqual(seen("zz")["mac"], "")
        for n in range(30):
            seen(f"02:00:00:00:00:{n:02x}")
        self.assertEqual(len(server.known_tvs()), 20)
        self.assertIn("02:00:00:00:00:1d", server.known_tvs())
        self.assertLess(server.KNOWN.stat().st_size, 5000)

    def test_connecting_is_retried_quickly_but_sent_once(self):
        real, tries = http.client.HTTPConnection.connect, []

        def flaky(conn):
            tries.append(conn.timeout)
            if len(tries) < 3:
                raise TimeoutError
            real(conn)
        with mock.patch.object(http.client.HTTPConnection, "connect", flaky):
            server.tv_request("127.0.0.1", "keypress/Home", b"")
        self.assertEqual((len(tries), posts), (3, ["/keypress/Home"]))
        with mock.patch.object(http.client.HTTPConnection, "connect", side_effect=TimeoutError):
            self.assertRaises(TimeoutError, server.tv_request, "127.0.0.1", "query/device-info")
        self.assertEqual(sum(server.CONNECT_TRIES), server.TIMEOUT)

    def test_non_http_answer_is_oserror(self):
        with socket.create_server(("127.0.0.1", 0)) as s:
            def answer():
                c, _ = s.accept()
                with c:
                    c.recv(1000)
                    c.sendall(b"kein HTTP\r\n\r\n")
            threading.Thread(target=answer, daemon=True).start()
            with mock.patch.object(server, "TV_PORT", s.getsockname()[1]):
                self.assertRaises(OSError, server.tv_request, "127.0.0.1", "query/device-info")

    def test_only_real_errors_are_printed(self):
        for error, is_printed in ((ConnectionResetError(), False), (BrokenPipeError(), False), (RuntimeError("kaputt"), True)):
            with contextlib.redirect_stderr(io.StringIO()) as out:
                try:
                    raise error
                except Exception:
                    self.web.handle_error(None, ("192.168.0.5", 1))
            self.assertEqual(bool(out.getvalue()), is_printed, error)

    def release(self, server_py=None, notes="**Neu**\n\n- Erstens **fett** und [Link](https://x.y)\n- Zweitens\n\n**Installieren:** so", tag="v99.1", cut=0):
        """Stellt GitHub nach. Der neue Helfer ist der jetzige mit anderer Nummer."""
        source = (server.HERE / "server.py").read_text("utf-8")
        files = {"server.py": (server_py or source.replace(f'VERSION = "{server.VERSION}"', 'VERSION = "99.1"')).encode(), "index.html": b"neu", "neu.txt": b"dazu",
                 "known.json": b"{}", "cert.pem": b"x", "test_server.py": b"x"}
        answers = {f"/repos/{server.REPO}/releases/latest": json.dumps({"tag_name": tag, "body": notes}).encode(),
                   f"/repos/{server.REPO}/contents/web?ref=v99.1": json.dumps([{"name": n, "type": "file", "size": len(b)} for n, b in files.items()] + [{"name": "../x.py", "type": "file", "size": 1}]).encode()}
        answers.update({f"/{server.REPO}/v99.1/web/{n}": b[:len(b) - cut] for n, b in files.items()})
        return answers

    @contextlib.contextmanager
    def updating(self, answers):
        def github(host, path, limit=0):
            if path not in answers:
                raise OSError(path)
            return answers[path]
        server.newest_release.cache_clear()
        with tempfile.TemporaryDirectory() as d, mock.patch.object(server, "github", github), mock.patch.object(server, "HERE", pathlib.Path(d)), mock.patch.object(server, "restart") as restart:
            for name in ("server.py", "index.html", "cert.pem"):
                pathlib.Path(d, name).write_text("alt", "utf-8")
            yield pathlib.Path(d), restart
        server.newest_release.cache_clear()

    def test_update(self):
        with self.updating(self.release()) as (folder, restart):
            status = json.loads(self.ask("/api/update")[1])
            self.assertEqual(status, {"version": server.VERSION, "latest": "99.1", "isNew": True, "notes": ["Erstens fett und Link", "Zweitens"]})
            self.assertEqual(self.ask("/api/update", {"version": "98"})[0], 400)
            self.assertEqual(self.ask("/api/update", {"version": "99.1"}, {})[0], 403)
            self.assertEqual({f.read_text("utf-8") for f in folder.iterdir()}, {"alt"})
            self.assertEqual(self.ask("/api/update", {"version": "99.1"})[0], 200)
            self.assertEqual({f.name for f in folder.iterdir()}, {"server.py", "index.html", "neu.txt", "cert.pem"})
            self.assertEqual(((folder / "index.html").read_text(), (folder / "cert.pem").read_text()), ("neu", "alt"))
            self.assertIn('VERSION = "99.1"', (folder / "server.py").read_text("utf-8"))
            restart.assert_called_once()

    def test_failed_update_keeps_old_files(self):
        real = os.replace

        def full(a, b):
            if pathlib.Path(b).name == "neu.txt":
                raise OSError("voll")
            real(a, b)
        for name, answers, replace in (("Syntax", self.release("kaputt("), real), ("andere Version", self.release("print('98')"), real),
                                       ("abgeschnitten", self.release(cut=1), real), ("Speicher voll", self.release(), full)):
            with self.subTest(name), self.updating(answers) as (folder, restart), mock.patch.object(server.os, "replace", replace):
                self.assertEqual(self.ask("/api/update", {"version": "99.1"})[0], 504)
                self.assertEqual({f.name: f.read_text("utf-8") for f in folder.iterdir()}, dict.fromkeys(("server.py", "index.html", "cert.pem"), "alt"))
                restart.assert_not_called()

    def test_no_update(self):
        for answers in ({}, self.release(tag="v0.9"), self.release(tag="v" + server.VERSION), self.release(tag="v1.9/../x")):
            with self.updating(answers) as (_, restart):
                self.assertFalse(json.loads(self.ask("/api/update")[1])["isNew"])
                self.assertEqual(self.ask("/api/update", {"version": "0.9"})[0], 400)
                restart.assert_not_called()
        self.assertGreater(server.number("1.10"), server.number("1.9"))

    @unittest.skipIf(os.name == "nt", "Windows ersetzt keinen laufenden Prozess")
    def test_real_update_with_restart(self):
        """Ein echter Helfer aktualisiert sich über ein nachgestelltes GitHub und läuft im selben Prozess weiter."""
        source = (server.HERE / "server.py").read_text("utf-8")
        answers = {}

        class Github(FakeTv):
            def do_GET(self):
                body = answers.get(self.path, b"")
                self.send_response(200 if body else 404)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
        hub = ThreadingHTTPServer(("127.0.0.1", 0), Github)
        threading.Thread(target=hub.serve_forever, daemon=True).start()
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        local = re.sub(r"HTTPSConnection\(host", f'HTTPConnection("127.0.0.1:{hub.server_port}"', source)
        self.assertNotEqual(local, source)
        answers.update(self.release(local.replace(f'VERSION = "{server.VERSION}"', 'VERSION = "99.1"')))
        with tempfile.TemporaryDirectory() as d:
            pathlib.Path(d, "server.py").write_text(local, "utf-8")
            process = subprocess.Popen([sys.executable, "server.py", str(port)], cwd=d, stdout=subprocess.DEVNULL)

            def ask(body=None):
                c = http.client.HTTPConnection("127.0.0.1", port, timeout=30)
                try:
                    c.request("POST" if body else "GET", "/api/update", body, {"X-Remote-TV": "1"})
                    return json.loads(c.getresponse().read())
                finally:
                    c.close()

            def wait_for(version):
                end = time.monotonic() + 20
                while time.monotonic() < end:
                    with contextlib.suppress(OSError):
                        if ask()["version"] == version:
                            return
                    time.sleep(0.1)
                self.fail(f"Version {version} kommt nicht")
            try:
                wait_for(server.VERSION)
                self.assertEqual(ask('{"version": "99.1"}'), {"ok": True})
                wait_for("99.1")
                self.assertIsNone(process.poll())
            finally:
                process.kill()
                process.wait()
                hub.shutdown()
                hub.server_close()

    def test_version_matches_android(self):
        gradle = (server.HERE.parent / "android/app/build.gradle.kts").read_text("utf-8")
        self.assertEqual(re.search(r'versionName = "(.+)"', gradle)[1], server.VERSION)

    def test_home_ip(self):
        self.assertTrue(all(map(self.is_home_ip, ("192.168.0.82", "10.1.1.1", "172.31.0.1"))))
        self.assertFalse(any(map(self.is_home_ip, ("8.8.8.8", "172.32.0.1", "127.0.0.1", "169.254.1.1", "x", ""))))


if __name__ == "__main__":
    unittest.main()
