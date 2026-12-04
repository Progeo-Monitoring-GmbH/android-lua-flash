# Store listing

Internal testers see the title, icon and short description in the Play Store. Descriptions and
graphics are only required once the app moves to closed testing or production; fill them in anyway.
The app itself is English, so English is the default language.

## Title (max. 30 characters)

`ProGeo Toolbox`

The launcher name is the same, `ProGeo Toolbox` (`app_name` in `app/src/main/res/values/strings.xml`).

## English (default)

**Short description** (max. 80 characters)

> Install ProGeo firmware on microBOX boards and M5Stack, set up Teltonika routers

**Description**

> ProGeo Toolbox is the service app for ProGeo technicians. It installs and configures the
> firmware of ProGeo monitoring devices on site, straight from the phone, with a USB-OTG cable.
>
> • microBOX boards (ESP8266): install the signed LUA_WLAN firmware and the device configuration,
>   guided step by step, with a serial monitor for checks
> • M5Stack CoreS3: write config.py from the provisioning QR code and update the MicroPython firmware
> • Teltonika routers (RUT241, RUT986, RUT901): set password and Wi-Fi, apply the configuration
>   template, update the firmware, check the mobile connection and send a setup report
> • Device profiles from QR codes, stored encrypted on the phone
> • Works offline: firmware releases are downloaded beforehand and their signatures are checked
>   before every installation
>
> Requires a ProGeo user account. For ProGeo staff and partners only.

## Deutsch

**Kurzbeschreibung** (max. 80 Zeichen)

> ProGeo-Firmware auf microBOX und M5Stack aufspielen, Teltonika-Router einrichten

**Beschreibung**

> ProGeo Toolbox ist die Service-App für ProGeo-Techniker. Sie spielt die Firmware von
> ProGeo-Messgeräten vor Ort auf und konfiguriert sie, direkt vom Handy per USB-OTG-Kabel.
>
> • microBOX-Platinen (ESP8266): signierte LUA_WLAN-Firmware und Gerätekonfiguration aufspielen,
>   Schritt für Schritt geführt, mit seriellem Monitor zur Kontrolle
> • M5Stack CoreS3: config.py aus dem QR-Code der Provisionierung schreiben und die
>   MicroPython-Firmware aktualisieren
> • Teltonika-Router (RUT241, RUT986, RUT901): Passwort und WLAN setzen, Konfigurationsvorlage
>   anwenden, Firmware aktualisieren, Mobilfunk prüfen und einen Einrichtungsbericht senden
> • Geräteprofile per QR-Code, verschlüsselt auf dem Handy gespeichert
> • Funktioniert offline: Firmware-Releases werden vorab geladen, ihre Signaturen vor jeder
>   Installation geprüft
>
> Erfordert ein ProGeo-Benutzerkonto. Nur für ProGeo-Mitarbeiter und Partner.

## Release notes for the first upload

```
<en-US>
First release for internal testing: microBOX flashing, M5Stack config and firmware, Teltonika router setup.
</en-US>
```

## Graphics (needed from closed testing on)

- Icon 512 × 512 PNG: `play-store/icon-512.png` (made with the launcher icon by `node design/logo/export.js`)
- Feature graphic 1024 × 500 PNG
- Phone screenshots: from `docs/screenshots/` (`tools/screenshots.ps1`), e.g. home, flash wizard,
  profile list, router setup, bundles. Use screenshots without real device tokens or passwords.
