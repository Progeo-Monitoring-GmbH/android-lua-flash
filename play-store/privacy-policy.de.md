<!--
ENTWURF – vor der Veröffentlichung rechtlich prüfen lassen. Alles in [eckigen Klammern] ausfüllen.
Die Angaben zur App entsprechen dem Code (Stand 2026-12-02). Den Text anpassen, sobald sich die App
ändert (neue Daten, neue Dienste, neue Berechtigungen). Die deutsche Fassung ist maßgeblich.
-->

# Datenschutzhinweis zur App „ProGeo LUA Flasher“

Stand: [Datum]

## 1. Verantwortlicher

ProGeo Monitoring GmbH
[Straße, PLZ Ort, Deutschland]
[E-Mail], [Telefon]

Datenschutzbeauftragter: [Name oder externer Dienstleister, Kontakt]

## 2. Zweck der App

Mit der App spielen ProGeo-Techniker vor Ort die Firmware von ProGeo-Messgeräten auf und
konfigurieren sie: microBOX-Platinen und M5Stack-Geräte per USB-Kabel, Teltonika-Router über deren
WLAN.

## 3. Verarbeitete Daten

**Anmeldung.** Sie melden sich mit Ihrem ProGeo-Benutzerkonto an. Die App speichert ein
Anmelde-Token verschlüsselt auf dem Handy. Ihr Passwort wird nicht auf dem Handy gespeichert.
[Prüfen: Anmeldeverhalten von progeo-core bestätigen.]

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

**Firmware.** Die App lädt Firmware-Releases und deren Signaturen vom ProGeo-Server. Dabei fallen nur
die üblichen Verbindungsdaten an (IP-Adresse, Zeitpunkt).

**Kamera.** Die Kamera dient nur zum Lesen von QR-Codes. Das Bild wird auf dem Handy ausgewertet und
weder gespeichert noch übertragen.

## 4. Speicherung auf dem Handy

- Profile, Routerdaten und Anmelde-Token liegen verschlüsselt auf dem Handy.
- Router-Änderungen ohne Netz bleiben gespeichert, bis sie gesendet sind.
- App-Daten sind von Android-Sicherungen und Cloud-Backups ausgenommen.
- Beim Deinstallieren der App werden alle ihre Daten auf dem Handy gelöscht.

## 5. Übermittlung und Empfänger

Die Daten werden verschlüsselt (HTTPS) an den ProGeo-Server `api.progeo.com` übertragen.
Betreiber des Servers ist [Hosting-Anbieter, Serverstandort, z. B. Rechenzentrum in Deutschland].
[Weitere Auftragsverarbeiter mit Standort und ggf. Rechtsgrundlage für Übermittlungen außerhalb der
EU nennen.]

Die App wird über Google Play verteilt. Für die Installation über Google Play gilt die
Datenschutzerklärung von Google. Die App enthält keine Werbung und keine Analyse-, Tracking- oder
Absturzberichtsdienste Dritter.

## 6. Rechtsgrundlage

[Durch die Rechtsberatung festzulegen, z. B. für Beschäftigte § 26 BDSG / Art. 88 DSGVO i. V. m.
Art. 6 Abs. 1 lit. b DSGVO; für Beschäftigte von Partnerfirmen Art. 6 Abs. 1 lit. f DSGVO
(berechtigtes Interesse an Betrieb und Wartung der Messgeräte).]

## 7. Speicherdauer auf dem Server

[Festzulegen, z. B.: Routerdaten und Berichte werden gespeichert, solange der Router im Einsatz ist,
und danach gelöscht.]

## 8. Ihre Rechte

Sie haben das Recht auf Auskunft (Art. 15 DSGVO), Berichtigung (Art. 16), Löschung (Art. 17),
Einschränkung der Verarbeitung (Art. 18), Datenübertragbarkeit (Art. 20) und Widerspruch (Art. 21).
Kontakt: [Kontakt aus Abschnitt 1]. Sie können sich außerdem bei einer
Datenschutz-Aufsichtsbehörde beschweren, z. B. [zuständige Landesbehörde].

## 9. Berechtigungen der App

| Berechtigung | Wofür |
|---|---|
| USB (beim Anschließen eines Geräts) | Verbindung zu microBOX-Platinen und M5Stack-Geräten über das USB-OTG-Kabel |
| Kamera | QR-Codes lesen (Profile, Router-Etiketten) |
| WLAN, Netzwerkstatus | Während der Einrichtung mit dem WLAN des Routers verbinden; erkennen, wann wieder Netz da ist |
| Internet | Anmeldung, Firmware-Downloads, Routerdaten |
| Benachrichtigungen | Angezeigt, während eine Platine geflasht wird oder eine Router-Sitzung offen ist |
| Vordergrunddienst, wach halten | Laufendes Flashen oder eine Router-Sitzung bei ausgeschaltetem Bildschirm weiterführen |
| Beim Start ausführen | Hintergrund-Abgleich der Routerdaten nach einem Neustart fortsetzen |
