<!--
ENTWURF – vor der Veröffentlichung rechtlich prüfen lassen.
Die Angaben zur App entsprechen dem Code (Stand 2026-12-03). Den Text anpassen, sobald sich die App
ändert (neue Daten, neue Dienste, neue Berechtigungen). Die deutsche Fassung ist maßgeblich.
-->

# Datenschutzhinweis zur App „ProGeo LUA Flasher“

Stand: 3. Dezember 2026

## 1. Verantwortlicher

ProGeo Monitoring Systeme und Services GmbH & Co. KG
Hauptstraße 2
DE-14979 Großbeeren
kontakt@progeo.com, +49 33701 22-0

## 2. Zweck der App

Mit der App spielen ProGeo-Techniker vor Ort die Firmware von ProGeo-Messgeräten auf und
konfigurieren sie: microBOX-Platinen und M5Stack-Geräte per USB-Kabel, Teltonika-Router über deren
WLAN. Die App ist für Beschäftigte von ProGeo und von Partnerfirmen bestimmt, die ProGeo-Messgeräte
installieren und warten.

## 3. Verarbeitete Daten

**Anmeldung.** Sie melden sich mit Ihrem ProGeo-Benutzerkonto an: mit Benutzername und Passwort,
gegebenenfalls mit dem Code der Zwei-Faktor-Anmeldung, oder mit einem Anmelde-QR-Code aus dem
ProGeo-Portal. Diese Angaben gehen nur zur Anmeldung an den ProGeo-Server. Die App speichert danach
ein Anmelde-Token und Ihren Benutzernamen verschlüsselt auf dem Handy. Ihr Passwort wird nicht
gespeichert. Ein Anmelde-QR-Code gilt nur einmal.

**Geräteprofile.** Profile enthalten die Konfiguration eines Geräts, auch Zugangsdaten wie
WLAN-Passwörter und Geräte-Tokens. Sie entstehen aus einem QR-Code oder werden aus einem
angeschlossenen Gerät gelesen, liegen verschlüsselt auf dem Handy und werden nur auf das
angeschlossene Gerät geschrieben. Die App sendet sie nicht an den ProGeo-Server.

**Router.** Wenn Sie einen Teltonika-Router einrichten, sendet die App an den ProGeo-Server:
- Seriennummer, Modell, Produktcode, IMEI, MAC-Adresse, Charge, Firmware-Version und den
  Zertifikats-Fingerabdruck des Routers
- die Zugangsdaten des Routers (Benutzername, Passwort, WLAN-Name und -Schlüssel) und die
  angewendete Konfigurationsvorlage
- Konfigurationssicherungen des Routers
- den Einrichtungsbericht: erledigte Schritte, Mobilfunkanbieter, Technik, Band, Signalwerte,
  SIM-Kartennummer (ICCID) und -Status, Zahl der verbundenen Geräte, Hersteller und Modell Ihres
  Handys und Ihre Notiz, falls Sie eine schreiben

Der Server protokolliert, welches Benutzerkonto eine Änderung vorgenommen hat.

**Firmware.** Die App lädt Firmware-Releases und deren Signaturen vom ProGeo-Server.

**Verbindungsdaten.** Bei jeder Verbindung zum ProGeo-Server fallen technisch die IP-Adresse Ihres
Handys, der Zeitpunkt und die aufgerufene Adresse an. Der Server schreibt sie in seine
Protokolldateien, um den Betrieb und die Sicherheit des Servers zu gewährleisten.

**Sicherungsdatei.** Unter Einstellungen → Sicherung können Sie Profile, Routerdaten (samt
Zugangsdaten) und noch nicht gesendete Router-Änderungen in eine Datei exportieren. Die Datei wird
mit einem Passwort verschlüsselt, das Sie selbst wählen; ohne dieses Passwort lässt sie sich nicht
lesen. Sie bestimmen, wo die Datei gespeichert wird. Speichern Sie sie bei einem Cloud-Dienst,
erhält dieser Dienst die verschlüsselte Datei. ProGeo erhält sie nicht.

**Kamera.** Die Kamera dient nur zum Lesen von QR-Codes. Das Bild wird auf dem Handy ausgewertet und
weder gespeichert noch übertragen.

## 4. Speicherung auf dem Handy

- Profile, Routerdaten und Anmelde-Token liegen verschlüsselt auf dem Handy. Der Schlüssel liegt im
  Android-Keystore und verlässt das Handy nicht.
- Router-Änderungen ohne Netz bleiben gespeichert, bis sie gesendet sind.
- App-Daten sind von Android-Sicherungen und Cloud-Backups ausgenommen. Eine Sicherung entsteht nur,
  wenn Sie selbst eine Sicherungsdatei exportieren (Abschnitt 3).
- Beim Abmelden wird das Anmelde-Token gelöscht. Beim Deinstallieren der App werden alle ihre Daten
  auf dem Handy gelöscht.

## 5. Übermittlung und Empfänger

Die Daten werden verschlüsselt (HTTPS) an den ProGeo-Server `api.progeo.com` übertragen. Diesen
Server betreibt ProGeo selbst. Er läuft auf gemieteter Hardware in einem Rechenzentrum in
Deutschland. Der Anbieter des Rechenzentrums verarbeitet die Daten nur in unserem Auftrag und auf
Grundlage eines Vertrags zur Auftragsverarbeitung (Art. 28 DSGVO). Weitere Empfänger gibt es nicht.
Die Daten werden nicht in Länder außerhalb der Europäischen Union übermittelt.

Innerhalb von ProGeo sehen die Daten nur die Beschäftigten, die Messgeräte und Router betreuen.

Die App wird über Google Play verteilt. Für die Installation und Aktualisierung über Google Play gilt
die Datenschutzerklärung von Google. Haben Sie auf Ihrem Handy zugestimmt, Nutzungs- und
Diagnosedaten an Google zu senden, meldet Android Abstürze der App an Google. ProGeo sieht in der
Google Play Console nur zusammengefasste Absturzstatistiken und technische Fehlerberichte, keine
Namen oder Konten der Nutzer. Die App selbst enthält keine Werbung und keine Analyse-, Tracking- oder
Absturzberichtsdienste Dritter.

## 6. Rechtsgrundlage

- Für Beschäftigte von ProGeo: Art. 6 Abs. 1 lit. b DSGVO. Die Nutzung der App gehört zu ihren
  Aufgaben im Arbeitsverhältnis.
- Für Beschäftigte von Partnerfirmen: Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist
  die fachgerechte Installation, der Betrieb und die Wartung der Messgeräte sowie die
  Nachvollziehbarkeit, wer einen Router eingerichtet oder geändert hat.
- Für die Aufbewahrung nach Außerbetriebnahme eines Routers (Abschnitt 7): Art. 6 Abs. 1 lit. f
  DSGVO. Unser berechtigtes Interesse ist, Ansprüche nachweisen oder abwehren zu können.
- Für die Verbindungsdaten in den Protokolldateien des Servers: Art. 6 Abs. 1 lit. f DSGVO. Unser
  berechtigtes Interesse ist der sichere und stabile Betrieb des Servers.

## 7. Speicherdauer auf dem Server

- Routerdaten, Konfigurationssicherungen und Einrichtungsberichte speichern wir, solange der Router
  von ProGeo betrieben wird, und danach bis zum Ende des dritten Kalenderjahres nach seiner
  Außerbetriebnahme. So können wir Ansprüche aus Installation und Wartung innerhalb der
  regelmäßigen Verjährungsfrist (§§ 195, 199 BGB) nachweisen oder abwehren.
- Ihr Benutzerkonto besteht, solange Sie für ProGeo tätig sind. Endet die Tätigkeit, wird es sofort
  gesperrt und spätestens nach 6 Monaten gelöscht. Der Vermerk, welches Konto eine Router-Änderung
  vorgenommen hat, bleibt beim Datensatz des Routers erhalten.
- Protokolldateien des Servers löschen wir nach 14 Tagen. Wird ein Sicherheitsvorfall untersucht,
  bewahren wir die betroffenen Einträge bis zum Abschluss der Untersuchung auf.
- Gesetzliche Aufbewahrungspflichten, etwa nach Handels- und Steuerrecht, bleiben unberührt.

## 8. Ihre Rechte

Sie haben das Recht auf Auskunft (Art. 15 DSGVO), Berichtigung (Art. 16), Löschung (Art. 17),
Einschränkung der Verarbeitung (Art. 18), Datenübertragbarkeit (Art. 20) und Widerspruch (Art. 21),
soweit die Verarbeitung auf Art. 6 Abs. 1 lit. f DSGVO beruht. Wenden Sie sich dazu an
<kontakt@progeo.com> oder an die Anschrift in Abschnitt 1.

Sie können sich außerdem bei einer Datenschutz-Aufsichtsbehörde beschweren. Für ProGeo zuständig
ist die Landesbeauftragte für den Datenschutz und für das Recht auf Akteneinsicht Brandenburg,
Stahnsdorfer Damm 77, 14532 Kleinmachnow, <https://www.lda.brandenburg.de>.

## 9. Berechtigungen der App

| Berechtigung | Wofür |
|---|---|
| USB (beim Anschließen eines Geräts) | Verbindung zu microBOX-Platinen und M5Stack-Geräten über das USB-OTG-Kabel |
| Kamera | QR-Codes lesen (Anmeldung, Profile, Router-Etiketten) |
| WLAN, Netzwerkstatus | Während der Einrichtung mit dem WLAN des Routers verbinden; erkennen, wann wieder Netz da ist |
| Internet | Anmeldung, Firmware-Downloads, Routerdaten |
| Benachrichtigungen | Angezeigt, während eine Platine geflasht wird oder eine Router-Sitzung offen ist |
| Vordergrunddienst, wach halten | Laufendes Flashen oder eine Router-Sitzung bei ausgeschaltetem Bildschirm weiterführen |
| Beim Start ausführen | Hintergrund-Abgleich der Routerdaten nach einem Neustart fortsetzen |

## 10. Änderungen

Ändert sich die App so, dass sie andere Daten verarbeitet, passen wir diesen Hinweis an. Das Datum
oben zeigt die aktuelle Fassung.
