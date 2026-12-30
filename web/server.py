"""Helfer für die Web-App: liefert die Oberfläche aus und reicht Befehle an den Roku-Fernseher weiter.

Start:  python server.py [Port]      (Standard 8080, braucht nur Python ab 3.9)

Nötig, weil Browser weder im WLAN suchen noch die Antworten des Fernsehers lesen dürfen.
Nur fürs Heimnetz gedacht: Wer die Seite öffnen kann, kann den Fernseher steuern. Nicht ins Internet freigeben.
"""
import functools
import http.client
import ipaddress
import json
import re
import socket
import ssl
import sys
import threading
import time
import urllib.error
from concurrent.futures import ThreadPoolExecutor
from html import unescape
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

HERE = Path(__file__).resolve().parent
KNOWN = HERE / "known.json"
# Erstellt zertifikat.py. Sind sie da, gibt es den Helfer zusätzlich über HTTPS.
CA, CERT, KEY = HERE / "ca.cer", HERE / "cert.pem", HERE / "key.pem"
TLS_PORT = 8443
TV_PORT = 8060
# Nach einer Pause schläft das WLAN des Fernsehers, die erste Antwort braucht dann einige Sekunden.
TIMEOUT = 5
# Verbindungsversuche in Sekunden, zusammen TIMEOUT. Setzt das WLAN kurz aus, wartet das System sonst 1 bis 3 s bis zum
# nächsten Versuch. Gesendet wird erst nach dem Verbinden, kein Befehl kommt also doppelt an.
CONNECT_TRIES = (0.3, 0.3, 0.4, 0.5, 0.5, 1, 2)
# So lange darf eine Antwort insgesamt dauern. TIMEOUT gilt nur für jeden einzelnen Lesevorgang.
DEADLINE = 10
FILES = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/manifest.webmanifest": ("manifest.webmanifest", "application/manifest+json"),
    "/sw.js": ("sw.js", "text/javascript; charset=utf-8"),
    "/manrope.ttf": ("manrope.ttf", "font/ttf"),
    "/icon-180.png": ("icon-180.png", "image/png"),
    "/icon-512.png": ("icon-512.png", "image/png"),
}
COMMAND = re.compile(r"keypress/(?:[A-Za-z]+|Lit_(?:[A-Za-z0-9_.~*!'()-]|%[0-9A-F]{2}){1,12})|launch/[A-Za-z0-9.]+")
HOME_NETS = [ipaddress.ip_network(n) for n in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")]
MAC = re.compile(r"[0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5}")
MAX_KNOWN = 20


def is_home_ip(text):
    try:
        ip = ipaddress.IPv4Address(text)
    except ValueError:
        return False
    return any(ip in net for net in HOME_NETS)


def is_local_host(header):
    """Lässt nur Adressen und Namen aus dem Heimnetz zu, sonst könnte eine fremde Domain auf den Helfer zeigen."""
    host = header.rsplit(":", 1)[0].lower()
    return host in ("localhost", "127.0.0.1") or is_home_ip(host) or re.fullmatch(r"[a-z0-9-]+(\.(local|lan|home|fritz\.box))?", host) is not None


def tv_request(ip, path, data=None, limit=64_000):
    """Fragt den Fernseher. Folgt keinen Umleitungen: Ein falscher Fernseher könnte damit auf Dienste dieses Geräts zeigen."""
    conn = connect(ip)
    timer = None
    try:
        timer = threading.Timer(DEADLINE, hang_up, (conn.sock,))
        timer.daemon = True
        timer.start()
        conn.request("GET" if data is None else "POST", f"/{path}", data)
        with conn.getresponse() as r:
            if not 200 <= r.status < 300:
                raise urllib.error.HTTPError(path, r.status, r.reason, r.headers, None)
            body = r.read(limit + 1)
        if len(body) > limit or timer.finished.is_set():
            raise OSError("Antwort ist zu groß oder zu langsam")
        return body, r.headers.get_content_type()
    except http.client.HTTPException as e:
        raise OSError("Antwort ist kein gültiges HTTP") from e
    finally:
        if timer:
            timer.cancel()
        conn.close()


def connect(ip):
    for seconds in CONNECT_TRIES:
        conn = http.client.HTTPConnection(ip, TV_PORT, timeout=seconds)
        try:
            conn.connect()
            conn.sock.settimeout(TIMEOUT)
            return conn
        except TimeoutError:
            conn.close()
    raise TimeoutError("Fernseher antwortet nicht")


def hang_up(sock):
    try:
        sock.shutdown(socket.SHUT_RDWR)
    except OSError:
        pass  # Schon geschlossen.


def tag(xml, name):
    m = re.search(rf"<{name}(?: [^<>]*)?>([^<]*)</{name}>", xml)
    return unescape(m[1])[:64] if m else ""


def known_tvs():
    """Schon einmal gefundene Fernseher nach MAC-Adresse. Ausgeschaltet antworten sie auf keine Suche mehr."""
    try:
        return json.loads(KNOWN.read_text("utf-8"))
    except (OSError, ValueError):
        return {}


def remember(info):
    known = known_tvs()
    tv = {k: info[k] for k in ("ip", "name", "model", "size", "mac")}
    if info["mac"] and known.get(info["mac"]) != tv:
        try:
            KNOWN.write_text(json.dumps(dict([*known.items(), (info["mac"], tv)][-MAX_KNOWN:])), "utf-8")
        except OSError as e:
            print("Fernseher lässt sich nicht merken:", e, flush=True)


def tv_info(ip):
    try:
        xml = tv_request(ip, "query/device-info")[0].decode()
    except TimeoutError:
        xml = tv_request(ip, "query/device-info")[0].decode()
    vendor, mac = tag(xml, "vendor-name"), tag(xml, "wifi-mac")
    info = {
        "ip": ip,
        "name": f"{vendor.capitalize() if len(vendor) > 3 else vendor} Roku TV".strip(),
        "model": tag(xml, "model-name"),
        "size": tag(xml, "screen-size"),
        "mac": mac if MAC.fullmatch(mac) else "",
        "on": tag(xml, "power-mode") == "PowerOn",
        "controllable": tag(xml, "ecp-setting-mode") not in ("limited", "disabled"),
    }
    remember(info)
    return info


def tv_status(ip):
    with ThreadPoolExecutor(3) as pool:
        info, app, player = pool.submit(tv_info, ip), pool.submit(tv_request, ip, "query/active-app"), pool.submit(tv_request, ip, "query/media-player")
        info = info.result()
        if info["controllable"]:
            m = re.search(r'<app id="([^"]+)"[^<>]*>([^<]*)</app>', app.result()[0].decode())
            info["app"] = {"id": m[1], "name": unescape(m[2])} if m else None
            try:
                m = re.search(r'<player [^<>]*state="([a-z]+)"', player.result()[0].decode())
            except OSError:
                m = None  # Ältere Geräte kennen die Abfrage nicht.
            info["play"] = m[1] if m else ""
    return info


@functools.lru_cache(maxsize=64)
def tv_icon(ip, app):
    body, kind = tv_request(ip, f"query/icon/{app}", limit=2_000_000)
    # Kein SVG, darin könnte ein Skript stecken.
    if kind not in ("image/png", "image/jpeg", "image/webp", "image/gif"):
        raise ValueError("Bild")
    return body, kind


def discover():
    ask = b'M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: "ssdp:discover"\r\nMX: 1\r\nST: roku:ecp\r\n\r\n'
    # Rechner mit VPN haben mehrere Netze, gefragt wird in jedem.
    local = {a[4][0] for a in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET)}
    sockets = []
    for address in {"0.0.0.0"} | {a for a in local if not a.startswith("127.")}:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            s.bind((address, 0))
            s.setblocking(False)
            sockets.append(s)
        except OSError:
            s.close()
    found, end, next_ask = set(), time.monotonic() + 2.6, 0
    try:
        while time.monotonic() < end:
            if time.monotonic() >= next_ask:
                next_ask = time.monotonic() + 0.7
                for s in sockets:
                    try:
                        s.sendto(ask, ("239.255.255.250", 1900))
                    except OSError:
                        pass
            for s in sockets:
                try:
                    data, sender = s.recvfrom(2048)
                    if b"roku" in data.lower() and is_home_ip(sender[0]):
                        # Nach dem ersten Treffer nur noch kurz auf weitere Fernseher warten.
                        if not found:
                            end = min(end, time.monotonic() + 0.5)
                        found.add(sender[0])
                except OSError:
                    pass
            time.sleep(0.02)
    finally:
        for s in sockets:
            s.close()

    def info_or_none(ip):
        try:
            return tv_info(ip)
        except (OSError, ValueError):
            return None

    with ThreadPoolExecutor(4) as pool:
        tvs = [i for i in pool.map(info_or_none, sorted(found)) if i]
    awake = {t["mac"] for t in tvs}
    return tvs + [{**t, "on": False, "asleep": True} for mac, t in known_tvs().items() if mac not in awake]


def wake(mac):
    raw = bytes.fromhex(mac.replace(":", "").replace("-", ""))
    if len(raw) != 6:
        raise ValueError("MAC-Adresse")
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        s.sendto(b"\xff" * 6 + raw * 16, ("255.255.255.255", 9))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    # Kopf und Inhalt in einem Paket und ohne Sammelpause, sonst wartet das Handy im WLAN auf die zweite Hälfte.
    wbufsize = -1
    disable_nagle_algorithm = True
    timeout = 60

    def reply(self, status, body=b"", kind="application/json", cache="no-store"):
        if not isinstance(body, bytes):
            body = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache)
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; frame-ancestors 'none'")
        self.end_headers()
        self.wfile.write(body)

    def handle_api(self, action):
        try:
            action()
        except urllib.error.HTTPError as e:
            self.reply(403 if e.code == 403 else 502, {"error": "blocked" if e.code == 403 else "tv"})
        except OSError:
            self.reply(504, {"error": "unreachable"})
        except (ValueError, KeyError, TypeError):
            self.reply(400, {"error": "bad request"})

    def home_ip(self, ip):
        if not isinstance(ip, str) or not is_home_ip(ip):
            raise ValueError("Adresse")
        return ip

    def do_GET(self):
        if not is_local_host(self.headers.get("Host", "")):
            return self.reply(403)
        url = urlsplit(self.path)
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        if url.path in FILES:
            name, kind = FILES[url.path]
            return self.reply(200, (HERE / name).read_bytes(), kind, "no-cache" if name in ("index.html", "manifest.webmanifest", "sw.js") else "max-age=604800")
        if url.path == "/zertifikat" and CA.exists():
            return self.reply(200, CA.read_bytes(), "application/x-x509-ca-cert")
        if url.path == "/api/discover":
            return self.handle_api(lambda: self.reply(200, discover()))
        if url.path == "/api/tv":
            return self.handle_api(lambda: self.reply(200, tv_status(self.home_ip(query["ip"]))))
        if url.path == "/api/icon":
            def icon():
                if not re.fullmatch(r"[A-Za-z0-9.]+", query["id"]):
                    raise ValueError("App")
                body, kind = tv_icon(self.home_ip(query["ip"]), query["id"])
                self.reply(200, body, kind, "max-age=604800")
            return self.handle_api(icon)
        self.reply(404)

    def do_POST(self):
        length = self.headers.get("Content-Length", "")
        # Den eigenen Kopf können fremde Webseiten nicht mitschicken, sie kommen so nicht an die Tasten.
        if not is_local_host(self.headers.get("Host", "")) or self.headers.get("X-Remote-TV") != "1" or not length.isdigit() or int(length) > 2000:
            self.close_connection = True
            return self.reply(403)
        raw = self.rfile.read(int(length))

        def send():
            data = json.loads(raw)
            if self.path == "/api/send":
                if not COMMAND.fullmatch(data["command"]):
                    raise ValueError("Befehl")
                tv_request(self.home_ip(data["ip"]), data["command"], b"")
            elif self.path == "/api/wake":
                wake(data["mac"])
            else:
                return self.reply(404)
            self.reply(200, {"ok": True})
        self.handle_api(send)

    def log_message(self, *args):
        pass


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 64

    def handle_error(self, request, client_address):
        # Handys brechen Verbindungen ständig ab, etwa beim Sperren. Das ist kein Fehler.
        if not isinstance(sys.exc_info()[1], (ConnectionError, ssl.SSLError)):
            super().handle_error(request, client_address)


def secure_server(address):
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(CERT, KEY)
    server = Server(address, Handler)
    # Den Handschlag macht erst der Thread der Verbindung, sonst hält ein stummes Gerät alle anderen auf.
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    return server


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
    server = Server(("0.0.0.0", port), Handler)
    names = sorted({a[4][0] for a in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET) if is_home_ip(a[4][0])})
    print("Remote TV läuft. Im Browser öffnen:", *[f"http://{n}:{port}" for n in names or ["<Adresse dieses Geräts>"]], flush=True)
    if CERT.exists():
        try:
            threading.Thread(target=secure_server(("0.0.0.0", TLS_PORT)).serve_forever, daemon=True).start()
            print(f"Mit HTTPS auf Port {TLS_PORT}", flush=True)
        except OSError as e:
            print("HTTPS geht nicht:", e, flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
