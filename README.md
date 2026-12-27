# Remote TV (Private)

Eigene Fernbedienung für einen Roku-Fernseher im Heimnetz: als Android-App und als Web-App fürs iPhone. Ohne Werbung, ohne Konto, ohne Abo.

![Ansichten der Android-App](docs/ansichten.png)

## Was sie kann

- Steuerkreuz, OK, Zurück, Startseite, Optionen, Lautstärke, Stumm, Wiedergabe und Spulen
- YouTube, Netflix, Prime Video, Disney Plus und WOW direkt starten
- Zwischen den Eingängen wechseln (HDMI 1 bis 3 und Kabelfernsehen)
- Text ins Suchfeld am Fernseher schreiben
- Fernseher ein- und ausschalten
- Anzeigen, welche App läuft und ob gerade abgespielt oder pausiert wird
- Fernseher im WLAN suchen und sich beim nächsten Start selbst verbinden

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

> **Nicht ins Internet freigeben.** Wer die Seite im Heimnetz öffnen kann, kann den Fernseher bedienen. Eine Anmeldung gibt es nicht.

## Wenn es hakt

| Problem | Abhilfe |
|---|---|
| Kein Fernseher gefunden | Gleiches WLAN? Fernseher an? Sonst die Adresse von Hand eingeben, sie steht am Fernseher unter Einstellungen > Netzwerk. |
| Ausgeschalteter Fernseher wird nicht gefunden | Einmal bei eingeschaltetem Fernseher suchen. Danach merkt ihn sich der Helfer (Web-App) oder das Handy (Android) und kann ihn über Ein/Aus wecken. Das dauert rund 10 Sekunden. |
| „Der Fernseher lässt die Steuerung noch nicht zu“ | Netzwerkzugriff wie oben beschrieben auf „Aktiviert“ stellen. |
| Tasten reagieren manchmal erst nach 2 Sekunden | Der Fernseher ist kurz aus dem WLAN verschwunden. Ein Netzwerkkabel am Fernseher hilft. |
| Seite lädt auf dem iPhone nicht | Läuft der Helfer? Adresse mit `http://` eingeben, nicht `https://`. |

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
