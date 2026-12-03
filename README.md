# Bluetooth-Maus und Tastatur

Verwende ein Android-Gerät als Bluetooth-Touchpad, Tastatur oder beides. Die App verwendet das klassische Bluetooth-HID-Profil. Der Empfänger verwendet seine integrierte Bluetooth-Unterstützung.

## Verbinden

1. Wähle in der App die Rolle **Maus**, **Tastatur** oder **Maus und Tastatur**.
2. Tippe für die erste Kopplung auf **Kopplung vorbereiten** und anschließend auf **Für Zielgeräte sichtbar machen**. Suche das Android-Gerät am Empfänger und bestätige die Kopplung.
3. Wähle das gekoppelte Ziel in der App und tippe auf **Verbinden**. Die App merkt sich das zuletzt verbundene Gerät. Ist Bluetooth vorübergehend ausgeschaltet, merkt sich die App die aktuelle Auswahl, bis die Liste wieder verfügbar ist. Wenn das ausgewählte Gerät in der Liste der gekoppelten Geräte fehlt, bleibt die Zielauswahl offen. Wenn der Empfänger die Eingabeverbindung öffnen muss, verbinde dort während der Registrierung das HID-Profil.

Ein Finger auf dem Touchpad steuert den Zeiger. Ziehe mit zwei Fingern, um zu scrollen. Halte die linke Maustaste mit einem Finger und bewege den anderen auf dem Touchpad, um zu ziehen. Mit **Katzenpfoten als Maustasten** in den Optionen erhalten beide Tasten ein Pfotensymbol. Die App speichert diese Einstellung. Die Bildschirmtastatur verwendet eine deutsche QWERTZ-Belegung. Stelle das passende Layout auch am Empfänger ein. Strg, Umschalt, Alt und AltGr gelten für die nächste Taste. Bei überlappenden Zeichentasten löst die neu berührte Taste die bisherige ab.

Die Rolle lässt sich in den Optionen bei laufender Verbindung ändern. Android meldet das HID-Profil neu an. Manche Empfänger speichern den Deskriptor der ersten Kopplung und brauchen dann eine neue Eingabeverbindung oder eine erneute Kopplung.

**⇪** schaltet die Feststelltaste am Zielgerät um. **⇪ an** erscheint, sobald das Zielgerät bestätigt, dass die Feststelltaste aktiv ist.

## Bewegungstest

Aktiviere **Zufällige Mausbewegung testen** in den Optionen der Rollen mit Maus. Alle zwei bis fünf Minuten sendet die App zwei zufällige Bewegungen über je zwei bis vier relative HID-Einheiten. Nach der zweiten Hinbewegung wartet die App auf dem Sender die gewählte Mindestpause von 5 bis 100 Millisekunden ab und sendet beide Gegenbewegungen in umgekehrter Reihenfolge. Trifft während der Pause eine manuelle Zeigerbewegung, ein Scrollschritt oder ein Maustastendruck ein, sendet die App die ausstehenden Gegenbewegungen sofort vor der manuellen Eingabe.

Bluetooth kann die Berichte am Empfänger mit kürzeren oder längeren Abständen zustellen. Die Summe der relativen HID-Bewegungen ist null. Zeigerbeschleunigung und Bildschirmränder können die sichtbare Rückkehr zum Ausgangspunkt beeinflussen.

Der Android-Vordergrunddienst führt den Test auch bei ausgeschaltetem Bildschirm fort, solange Bluetooth verbunden bleibt. Die App zeigt die geplante lokale Uhrzeit des nächsten Impulses. In der Android-Benachrichtigung zählt ein Countdown bis dahin herunter. Wenn Android die Benachrichtigung blockiert, führt **Test-Benachrichtigung erlauben** in den Mausoptionen zu den passenden Systemeinstellungen. Sind zum geplanten Zeitpunkt Maustasten gedrückt, startet der Impuls nach Freigabe der letzten Taste. Während des Tests hält der Dienst die CPU aktiv und erhöht dadurch den Stromverbrauch. Der Schalter in der App und **Test beenden** in der Benachrichtigung stoppen die Testbewegungen. **Trennen** beendet die gesamte Bluetooth-Sitzung.

## APK und lokaler Build

Die Bluetooth-HID-Geräterolle setzt Android 9 (API 28) und Unterstützung im Bluetooth-Stack des Senders voraus. Android verlangt auf neueren Geräten die Berechtigung **Geräte in der Nähe**. Installierbare Builds stehen unter [Releases](../../releases).

Für einen lokalen Build benötigst du ein JDK mit `javac` und `keytool`, das Paket `platforms;android-36`, die Android SDK Build Tools 36.0.0, GNU `realpath` und `zip`. Setze `ANDROID_HOME` auf das SDK-Verzeichnis.

```bash
./build.sh build/work build/Bluetooth-Maus.apk
```

Der Build führt die Bewegungstests sowie die Tests für Rollen und Berichtsformate aus. Er signiert mit dem lokalen Android-Debugschlüssel und erzeugt einen fehlenden Keystore erst nach erfolgreicher Kompilierung. `BTMAUS_DEBUG_KEYSTORE` kann einen alternativen Debug-Keystore festlegen. Relative Pfade für Arbeitsverzeichnis, APK, SDK und Keystore beziehen sich auf das Verzeichnis, aus dem du das Skript aufrufst. Geräte verlangen für ein direktes Update dieselbe Signatur wie bei der vorhandenen Installation.

Bei gleichem Quellstand, gleichen Build-Werkzeugen und gleichem Keystore erzeugt der Build eine bytegleiche APK. Das Skript ersetzt eine vorhandene APK erst, nachdem die Signatur der neuen Datei erfolgreich geprüft wurde. Verwende als APK-Ziel einen Dateipfad auf einem Dateisystem, das atomare Umbenennungen im Zielverzeichnis unterstützt.

Die Prüfung für den APK-Zielpfad und den Schutz des Signaturschlüssels benötigt das JDK und GNU `realpath`.

```bash
bash tests/check-build-output.sh build/checks
```
