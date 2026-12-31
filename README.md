# Remote TV (Private)

Eigene Fernbedienung für einen Roku-Fernseher im Heimnetz: als Android-App und als Web-App fürs iPhone. Ohne Werbung, ohne Konto, ohne Abo.

![Ansichten der Android-App](docs/ansichten.png)

## Was sie kann

- Steuerkreuz, OK, Zurück, Startseite, Optionen, Lautstärke, Stumm, Wiedergabe und Spulen
- YouTube, Netflix, Prime Video, Disney Plus und WOW direkt starten
- Zwischen den Eingängen wechseln (HDMI 1 bis 3 und Kabelfernsehen)
- Text ins Suchfeld am Fernseher schreiben, neuer Text ersetzt den vorigen
- Fernseher ein- und ausschalten
- Anzeigen, welche App läuft und ob gerade abgespielt oder pausiert wird
- Hochkant und waagerecht bedienen, die Tasten ordnen sich passend an
- Fernseher im WLAN suchen und sich beim nächsten Start selbst verbinden
- Neue Versionen melden und auf Wunsch gleich einspielen

Entwickelt und getestet mit einem Sharp Roku TV (50FJ2E, Roku OS 16). Die Namen der Eingänge und die Auswahl der Apps stehen fest im Code: in `Roku.kt` für Android und in `index.html` für die Web-App.

## Vorbereitung am Fernseher

Der Fernseher muss die Steuerung aus dem Netzwerk erlauben:

**Einstellungen > System > Erweiterte Systemeinstellungen > Steuerung durch mobile Apps > Netzwerkzugriff > Aktiviert**

Handy und Fernseher müssen im selben Netzwerk sein. Gast-WLANs trennen Geräte oft voneinander.

## Android-App installieren

1. Die APK aus dem neuesten [Release](../../releases/latest) aufs Handy laden (Android 8 oder neuer).
2. Datei antippen und die Installation aus dieser Quelle erlauben.

## Web-App auf dem iPhone

Browser dürfen einen Fernseher nicht direkt steuern. Deshalb läuft auf einem Gerät im Heimnetz ein kleiner Helfer. Er braucht nur Python ab Version 3.9, sonst nichts.

```
python web/server.py 8080
```

Beim Start zeigt er die Adresse an, zum Beispiel `http://192.168.0.10:8080`. Diese in Safari öffnen und über „Teilen“ > „Zum Home-Bildschirm“ ablegen. Das Gerät mit dem Helfer muss eingeschaltet bleiben.

### Auch ohne Netz starten (freiwillig)

Ohne Verbindung zum Helfer bleibt die App auf dem iPhone beim Öffnen schwarz. Mit HTTPS legt sie sich auf dem Handy ab und zeigt stattdessen, woran es liegt. Dafür braucht es ein eigenes Zertifikat:

1. Auf dem Gerät mit dem Helfer `python web/zertifikat.py` ausführen (braucht `openssl`) und den Helfer neu starten.
2. Auf dem iPhone in Safari `http://<Adresse>:8080/zertifikat` öffnen und das Laden erlauben. Dann in den Einstellungen das geladene Profil installieren. Der Fingerabdruck unter „Weitere Details“ muss mit dem aus Schritt 1 übereinstimmen.
3. Unter Einstellungen > Allgemein > Info > Zertifikatsvertrauenseinstellungen „Remote TV Aussteller“ einschalten.
4. `https://<Adresse>:8443` in Safari öffnen, zum Home-Bildschirm hinzufügen und von dort einmal im WLAN starten.

Das Zertifikat gilt nur für diese eine Adresse und 825 Tage. Danach oder bei einer neuen Adresse die Schritte wiederholen. Rückgängig machst du alles, indem du das Profil auf dem iPhone unter Allgemein > VPN und Geräteverwaltung löschst.

> **Nicht ins Internet freigeben.** Wer die Seite im Heimnetz öffnen kann, kann den Fernseher bedienen. Eine Anmeldung gibt es nicht.

## Updates

Beim Öffnen sehen beide Apps nach, ob es hier ein neueres [Release](../../releases/latest) gibt, und bieten es an. Eingespielt wird erst nach einem Tipp auf „Jetzt aktualisieren“. „Später“ schiebt den Hinweis auf den nächsten Tag. Von Hand geht es über das Feld mit dem Namen des Fernsehers und „Nach Update suchen“.

- **Android:** Die App lädt die APK und vergleicht sie mit der Prüfsumme von GitHub. Beim ersten Mal muss man erlauben, dass sie Apps installieren darf. Danach schließt sich die App, und man öffnet sie neu.
- **Web-App:** Der Helfer lädt die Dateien aus `web/`, probiert den neuen Helfer aus, tauscht alles aus und startet sich neu. Klappt etwas nicht, bleiben die alten Dateien. Er braucht dafür Schreibrechte in seinem Ordner. Das Zertifikat und der gemerkte Fernseher bleiben, wie sie sind.

Updates gibt es ab Version 1.9. Ältere Versionen müssen einmal von Hand ersetzt werden.

## Wenn es hakt

| Problem | Abhilfe |
|---|---|
| Kein Fernseher gefunden | Gleiches WLAN? Fernseher an? Sonst die Adresse von Hand eingeben, sie steht am Fernseher unter Einstellungen > Netzwerk. |
| Ausgeschalteter Fernseher wird nicht gefunden | Einmal bei eingeschaltetem Fernseher suchen. Danach merkt ihn sich der Helfer (Web-App) oder das Handy (Android) und kann ihn über Ein/Aus wecken. Das dauert rund 10 Sekunden. |
| „Der Fernseher lässt die Steuerung noch nicht zu“ | Netzwerkzugriff wie oben beschrieben auf „Aktiviert“ stellen. |
| Tasten reagieren manchmal erst nach 2 Sekunden | Der Fernseher ist kurz aus dem WLAN verschwunden. Ein Netzwerkkabel am Fernseher hilft. |
| „Die App lädt nicht“ | Auf „Neu laden“ tippen. Das holt die Seite frisch vom Helfer, dafür muss das Handy im WLAN sein. |
| Seite lädt auf dem iPhone nicht | Läuft der Helfer? Port 8080 gehört zu `http://`, Port 8443 zu `https://`. |

## Selbst bauen

Gebraucht werden JDK 17 und das Android SDK mit Plattform 37. Der Pfad zum SDK gehört in `android/local.properties` (`sdk.dir=...`).

```
cd android
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Die APK liegt danach unter `android/app/build/outputs/apk/release/`. Sie ist mit dem Debug-Schlüssel des jeweiligen Rechners signiert. Eine auf einem anderen Rechner gebaute Version lässt sich deshalb nicht über eine vorhandene installieren.

Tests für den Helfer:

```
cd web
python -m unittest test_server
```

### Neue Version veröffentlichen

Die Nummer steht in `android/app/build.gradle.kts` und in `web/server.py`. Das Release braucht das Tag `v<Version>` und die APK unter dem Namen `Remote-TV-<Version>.apk`. Die ersten vier Listenpunkte der Beschreibung zeigen die Apps als Neuerungen an.

## Aufbau

```
android/   Android-App (Kotlin, Jetpack Compose)
web/       Web-App (index.html) und Helfer (server.py)
design/    Logo und App-Symbol
docs/      Bilder für diese Seite
```

Gesteuert wird über das External Control Protocol (ECP) von Roku auf Port 8060. Die Bilder der Apps lädt die Fernbedienung vom Fernseher, sie liegen nicht in diesem Repo.

## Lizenz

Der Code steht unter der [MIT-Lizenz](LICENSE). Die Schrift Manrope hat eine eigene Lizenz, die [SIL Open Font License](web/Manrope-OFL.txt).

Dies ist ein privates Projekt ohne Verbindung zu Roku, Sharp oder den genannten Streamingdiensten. Deren Namen und Marken gehören den jeweiligen Inhabern.
