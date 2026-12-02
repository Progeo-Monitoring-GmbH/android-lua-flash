<!--
DRAFT – have it reviewed legally before publishing. Fill in everything in [square brackets].
The statements about the app match the code (as of 2026-12-02). Update this text whenever the app
changes (new data, new services, new permissions). The German version is authoritative.
-->

# Privacy notice for the app "ProGeo LUA Flasher"

As of: [date]

## 1. Controller

ProGeo Monitoring GmbH
[street, postcode city, Germany]
[email], [phone]

Data protection officer: [name or external provider, contact]

## 2. Purpose of the app

ProGeo technicians use the app to install and configure the firmware of ProGeo monitoring devices on
site: microBOX boards and M5Stack devices over a USB cable, Teltonika routers over their Wi-Fi.

## 3. Data processed

**Login.** You sign in with your ProGeo user account. The app stores a login token on the phone in
encrypted form. Your password is not stored on the phone.
[Check: confirm the login behaviour of progeo-core.]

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

**Firmware.** The app downloads firmware releases and their signatures from the ProGeo server. It
sends nothing but the usual connection data (IP address, time).

**Camera.** The camera is used only to read QR codes. The image is processed on the phone and
neither stored nor transmitted.

## 4. Storage on the phone

- Profiles, router data and login token are stored encrypted.
- Router changes made without network are kept until they are sent.
- App data is excluded from Android backups and cloud backups.
- Uninstalling the app deletes all its data on the phone.

## 5. Transmission and recipients

The data is sent encrypted (HTTPS) to the ProGeo server `api.progeo.com`.
The server is operated by [hosting provider, server location, e.g. data centre in Germany].
[Name further processors with their location and the legal basis for any transfer outside the EU,
if applicable.]

The app is distributed through Google Play. Installing it from there is subject to Google's privacy
policy. The app contains no advertising and no third-party analytics, tracking or crash-reporting
services.

## 6. Legal basis

[To be determined by legal counsel, e.g. for employees Section 26 BDSG / Art. 88 GDPR together with
Art. 6(1)(b) GDPR; for staff of partner companies Art. 6(1)(f) GDPR (legitimate interest in the
operation and maintenance of the monitoring devices).]

## 7. Retention on the server

[To be determined, e.g.: router data and reports are kept as long as the router is in operation
and then deleted.]

## 8. Your rights

You have the right of access (Art. 15 GDPR), rectification (Art. 16), erasure (Art. 17), restriction
of processing (Art. 18), data portability (Art. 20) and to object (Art. 21). Contact [contact from
section 1]. You can also lodge a complaint with a data protection supervisory authority, e.g.
[competent state authority].

## 9. App permissions

| Permission | Used for |
|---|---|
| USB (on connecting a device) | Talking to microBOX boards and M5Stack devices over the USB-OTG cable |
| Camera | Reading QR codes (profiles, router labels) |
| Wi-Fi, network state | Connecting to the router's Wi-Fi during setup; noticing when the network is back |
| Internet | Login, firmware downloads, router data |
| Notifications | Shown while a board is flashed or a router session is open |
| Foreground service, keep awake | Keeping a running flash or router session alive when the screen turns off |
| Run at startup | Resuming background sync of router data after a restart |
