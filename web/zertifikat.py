"""Erstellt das Zertifikat für die HTTPS-Adresse des Helfers. Nur damit startet die Web-App auf dem iPhone auch ohne Netz.

Start:  python zertifikat.py [Adresse]      (ohne Adresse die eigene im Heimnetz, braucht openssl)

Das iPhone muss dem Zertifikat vertrauen. Deshalb gilt es nur für diesen Helfer, und der Schlüssel, mit dem sich
weitere ausstellen ließen, wird nach dem Erstellen weggeworfen.
"""
import hashlib
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
from pathlib import Path

from server import CA, CERT, KEY, TLS_PORT, is_home_ip

# Länger nimmt iOS keine Zertifikate an.
DAYS = "825"
CONFIG = """[req]
prompt = no
distinguished_name = name
[name]
CN = {name}
[ca]
basicConstraints = critical, CA:TRUE, pathlen:0
keyUsage = critical, keyCertSign
subjectKeyIdentifier = hash
nameConstraints = critical, permitted;IP:{ip}/255.255.255.255, permitted;DNS:{host}
[helfer]
basicConstraints = critical, CA:FALSE
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth
authorityKeyIdentifier = keyid
subjectAltName = IP:{ip}, DNS:{host}
"""


def own_ip():
    # Schickt nichts ab, das System wählt nur die Adresse, über die es senden würde.
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        s.connect(("192.0.2.1", 9))
        return s.getsockname()[0]


def create(ip, host):
    """Legt alles erst fertig an und tauscht es dann aus. Gibt den Fingerabdruck zurück."""
    os.umask(0o077)
    with tempfile.TemporaryDirectory() as tmp:
        def openssl(*args):
            subprocess.run(["openssl", *args], cwd=tmp, check=True, stdout=subprocess.DEVNULL)
        # Gleiche Namen hielten Browser für ein selbstsigniertes Zertifikat und lehnten es ab.
        for conf, name in (("ca.conf", "Remote TV Aussteller"), ("helfer.conf", "Remote TV Helfer")):
            Path(tmp, conf).write_text(CONFIG.format(name=name, ip=ip, host=host), "utf-8")
        for key in ("ca.key", "key.pem"):
            openssl("ecparam", "-name", "prime256v1", "-genkey", "-noout", "-out", key)
        openssl("req", "-x509", "-new", "-sha256", "-config", "ca.conf", "-extensions", "ca", "-key", "ca.key", "-days", DAYS, "-out", "ca.pem")
        openssl("req", "-new", "-config", "helfer.conf", "-key", "key.pem", "-out", "csr")
        openssl("x509", "-req", "-sha256", "-in", "csr", "-CA", "ca.pem", "-CAkey", "ca.key", "-CAcreateserial", "-days", DAYS,
                "-extfile", "helfer.conf", "-extensions", "helfer", "-out", "cert.pem")
        openssl("x509", "-in", "ca.pem", "-outform", "der", "-out", "ca.cer")
        for name, target in (("key.pem", KEY), ("cert.pem", CERT), ("ca.cer", CA)):
            shutil.move(Path(tmp, name), target)
    return hashlib.sha256(CA.read_bytes()).digest().hex(" ").upper()


if __name__ == "__main__":
    ip = sys.argv[1] if len(sys.argv) > 1 else own_ip()
    if not is_home_ip(ip):
        sys.exit(f"{ip} ist keine Adresse im Heimnetz. Beispiel: python zertifikat.py 192.168.0.10")
    name = re.sub(r"[^a-z0-9-]", "", socket.gethostname().split(".")[0].lower()) or "remote-tv"
    print("Fingerabdruck (SHA-256):", create(ip, f"{name}.local"))
    print(f"Jetzt den Helfer neu starten. Zertifikat fürs iPhone: http://{ip}:8080/zertifikat, danach die App: https://{ip}:{TLS_PORT}")
