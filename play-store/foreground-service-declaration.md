# Foreground service declaration

Apps targeting Android 14 or newer must declare each foreground service type in the Play Console
(App content → Foreground service permissions). The app uses one type, **connectedDevice**, in two
services (`AndroidManifest.xml`):

| Service | Runs while |
|---|---|
| `flash.FlashService` | a microBOX board is being flashed over USB-OTG |
| `router.RouterService` | a Teltonika router session is open (connected over the router's Wi-Fi) |

The M5Stack transfer runs without a foreground service.

The Play Console asks per type, so both services go into one answer. It is in English; paste the
text below.

## Feature description

> ProGeo Toolbox is the service app ProGeo technicians use to install firmware on ProGeo
> monitoring devices on site. The connectedDevice foreground service keeps the connection to the
> device the technician is working on open in two cases:
>
> 1. Flashing a microBOX board (ESP8266) over a USB-OTG cable. The job takes several minutes:
>    firmware image, file system image and device configuration are written one after another, and
>    the technician has to set a jumper and press the reset button on the board in between, with
>    both hands at the board. The phone screen turns off or another app comes to the front during
>    this time.
> 2. Setting up a Teltonika router over its Wi-Fi. A firmware upload to the router and the wait for
>    it to restart take several minutes, and the app has to stay connected to the router's Wi-Fi
>    and its web API throughout.
>
> Each service starts only when the user starts the job in the app (starts flashing, or connects to
> a router) and stops itself when the job ends or the router session is closed. While it runs, a
> notification shows the current step and progress.

## Impact if the task were deferred or interrupted

> An interrupted flash leaves the board with incomplete firmware: it does not start and has to be
> flashed again from the beginning. An interrupted router session loses the connection during a
> firmware upload or restart; the technician has to reconnect, find out what state the router is in
> and repeat the step. Both happen on site, often without a PC to recover the device.

## Video (link required, e.g. unlisted YouTube or a shared link)

`tools/record-fgs-video.ps1` records it on a real phone: it prints the steps below, records the
screen over adb (touches shown) until Enter, and joins both parts with English title cards into
`build/play-video/fgs-connected-device.mp4` (needs ffmpeg). For the flashing part connect adb over
Wi-Fi, since the OTG cable takes the phone's USB port. `-Parts flash` or `-Parts router` records one part.

Record the phone screen, ideally with a second camera on the device.
About 60–90 seconds, both parts in one video:

**Part 1: flashing a board**

1. Open the app, connect a microBOX board with the USB-OTG cable, pick a profile and start flashing.
   The notification "ProGeo Toolbox" appears.
2. Follow the first step (jumper, RST). While "Writing firmware … %" runs, press Home or turn the
   screen off for a few seconds.
3. Return to the app: the progress went on. Finish the job: the notification disappears.

**Part 2: router setup**

1. Open Routers, scan the router label and connect. The notification "Router" appears.
2. Start the firmware update. While it uploads, press Home.
3. Return to the app: the upload went on and the app waits for the restart. Close the session:
   the notification disappears.
