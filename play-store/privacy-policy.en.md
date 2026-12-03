<!--
DRAFT – have it reviewed legally before publishing.
The statements about the app match the code (as of 2026-12-03). Update this text whenever the app
changes (new data, new services, new permissions). The German version is authoritative.
-->

# Privacy notice for the app "ProGeo LUA Flasher"

As of: 3 December 2026

## 1. Controller

ProGeo Monitoring Systeme und Services GmbH & Co. KG
Hauptstraße 2
DE-14979 Großbeeren
kontakt@progeo.com, +49 33701 22-0

## 2. Purpose of the app

ProGeo technicians use the app to install and configure the firmware of ProGeo monitoring devices on
site: microBOX boards and M5Stack devices over a USB cable, Teltonika routers over their Wi-Fi. The
app is meant for staff of ProGeo and of partner companies who install and maintain ProGeo monitoring
devices.

## 3. Data processed

**Login.** You sign in with your ProGeo user account: with user name and password, plus the
two-factor code if your account uses one, or with a login QR code from the ProGeo portal. These go to
the ProGeo server only to log you in. The app then stores a login token and your user name on the
phone in encrypted form. Your password is not stored. A login QR code works only once.

**Device profiles.** Profiles hold the configuration of a device, including access data such as
Wi-Fi passwords and device tokens. They are created from a QR code or read from a connected device,
are stored on the phone in encrypted form and are only written to the device you connect. The app
does not send them to the ProGeo server.

**Routers.** When you set up a Teltonika router, the app sends to the ProGeo server:
- serial number, model, product code, IMEI, MAC address, batch, firmware version and the router's
  certificate fingerprint
- the router's access data (user name, password, Wi-Fi name and key) and the configuration template
  applied to it
- configuration backups of the router
- the setup report: setup steps done, mobile network operator, technology, band, signal values,
  SIM card number (ICCID) and state, number of connected clients, your phone's manufacturer and
  model, and your note if you write one

The server records which user account made each change.

**Firmware.** The app downloads firmware releases and their signatures from the ProGeo server.

**Connection data.** Every connection to the ProGeo server involves your phone's IP address, the
time and the address requested. The server writes them to its log files to keep the server running
and secure.

**Backup file.** Under Settings → Backup you can export profiles, router data (including access
data) and router changes not yet sent into a file. The file is encrypted with a password you choose;
without that password it cannot be read. You decide where the file is saved. If you save it to a
cloud service, that service receives the encrypted file. ProGeo does not receive it.

**Camera.** The camera is used only to read QR codes. The image is processed on the phone and
neither stored nor transmitted.

## 4. Storage on the phone

- Profiles, router data and login token are stored encrypted. The key is kept in the Android
  Keystore and does not leave the phone.
- Router changes made without network are kept until they are sent.
- App data is excluded from Android backups and cloud backups. A backup only exists if you export a
  backup file yourself (section 3).
- Logging out deletes the login token. Uninstalling the app deletes all its data on the phone.

## 5. Transmission and recipients

The data is sent encrypted (HTTPS) to the ProGeo server `api.progeo.com`. ProGeo operates this
server itself. It runs on rented hardware in a data centre in Germany. The data centre provider
processes the data only on our behalf, under a data processing agreement (Art. 28 GDPR). There are
no other recipients. The data is not transferred to countries outside the European Union.

Within ProGeo, only the staff who look after monitoring devices and routers see the data.

The app is distributed through Google Play. Installing and updating it from there is subject to
Google's privacy policy. If you have agreed on your phone to share usage and diagnostics data with
Google, Android reports crashes of the app to Google. In the Google Play Console ProGeo sees only
aggregated crash statistics and technical error reports, not the names or accounts of users. The
app itself contains no advertising and no third-party analytics, tracking or crash-reporting
services.

## 6. Legal basis

- For ProGeo employees: Art. 6(1)(b) GDPR. Using the app is part of their duties under the
  employment relationship.
- For staff of partner companies: Art. 6(1)(f) GDPR. Our legitimate interest is the proper
  installation, operation and maintenance of the monitoring devices, and knowing who set up or
  changed a router.
- For keeping data after a router is taken out of service (section 7): Art. 6(1)(f) GDPR. Our
  legitimate interest is being able to prove or defend claims.
- For the connection data in the server's log files: Art. 6(1)(f) GDPR. Our legitimate interest is
  the secure and stable operation of the server.

## 7. Retention on the server

- Router data, configuration backups and setup reports are kept as long as ProGeo operates the
  router, and after that until the end of the third calendar year after it was taken out of
  service. This lets us prove or defend claims from installation and maintenance within the
  regular limitation period (Sections 195, 199 German Civil Code, BGB).
- Your user account exists as long as you work for ProGeo. When that ends, it is locked at once and
  deleted after 6 months at the latest. The note of which account changed a router stays with the
  router's record.
- Server log files are deleted after 14 days. If a security incident is being investigated, we keep
  the entries concerned until the investigation is finished.
- Statutory retention obligations, for example under commercial and tax law, remain unaffected.

## 8. Your rights

You have the right of access (Art. 15 GDPR), rectification (Art. 16), erasure (Art. 17), restriction
of processing (Art. 18), data portability (Art. 20) and to object (Art. 21) where processing is based
on Art. 6(1)(f) GDPR. Contact <kontakt@progeo.com> or the address in section 1.

You can also lodge a complaint with a data protection supervisory authority. The authority
responsible for ProGeo is the Landesbeauftragte für den Datenschutz und für das Recht auf
Akteneinsicht Brandenburg, Stahnsdorfer Damm 77, 14532 Kleinmachnow, Germany,
<https://www.lda.brandenburg.de>.

## 9. App permissions

| Permission | Used for |
|---|---|
| USB (on connecting a device) | Talking to microBOX boards and M5Stack devices over the USB-OTG cable |
| Camera | Reading QR codes (login, profiles, router labels) |
| Wi-Fi, network state | Connecting to the router's Wi-Fi during setup; noticing when the network is back |
| Internet | Login, firmware downloads, router data |
| Notifications | Shown while a board is flashed or a router session is open |
| Foreground service, keep awake | Keeping a running flash or router session alive when the screen turns off |
| Run at startup | Resuming background sync of router data after a restart |

## 10. Changes

If the app changes so that it processes different data, we update this notice. The date at the top
shows the current version.
