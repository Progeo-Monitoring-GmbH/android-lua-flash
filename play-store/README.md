# Releasing the app on Google Play (internal testing)

The app is distributed through the Play Console's **internal testing** track: up to 100 people,
chosen by email address, install it from the Play Store. It is not visible to anyone else. Updates
reach the testers through the Play Store like any other app update.

| File | What |
|---|---|
| [listing.md](listing.md) | App title and descriptions (German and English) |
| [foreground-service-declaration.md](foreground-service-declaration.md) | Text and video script for the foreground service declaration (two services) |
| [privacy-policy.de.md](privacy-policy.de.md), [privacy-policy.en.md](privacy-policy.en.md) | Draft privacy notice for the users (GDPR); needs legal review |

Why internal testing and not a private app through Managed Google Play: the users don't need
company phones managed by an EMM, a normal Google account is enough. Internal testing releases are
not reviewed by Google and need no Data safety form. The app ID `com.progeo.luaflasher` also stays
free: a private Managed Google Play app can never become public, a test track app can move to
closed testing or production later.

Limits of internal testing:

- At most **100 testers** per app. More people → closed testing (needs Google's review and the
  Data safety form).
- Every tester must accept the invitation once (opt-in link) with the **same Google account** that
  is signed in to the Play Store on their phone.
- Phones without USB host support (`android.hardware.usb.host` is required) don't see the app.

## Status

| | Item | Who |
|---|---|---|
| ✅ | Release signing with the upload key ([main README](../README.md#release-google-play)) | done |
| ✅ | Release builds have no developer mode: no unsigned bundles, always `api.progeo.com` | done |
| ⬜ | Create the upload keystore and store it with its password in the password manager | admin |
| ⬜ | Google Play developer account for ProGeo (organization account; shared with manuSensor) | admin |
| ⬜ | Test a signed release build with real hardware: LUA board, router, M5Stack | team |
| ⬜ | Foreground service declaration and video ([details](foreground-service-declaration.md)) | team |
| ⬜ | Privacy notice reviewed and handed to the users ([draft](privacy-policy.de.md)) | legal |
| ⬜ | Data processing agreement (Art. 28 GDPR) with the provider of the rented server behind `api.progeo.com` | admin |
| ⬜ | Tester list (email addresses of their Google accounts) | team |

## Steps

1. **Developer account.** If ProGeo has none yet: [play.google.com/console/signup](https://play.google.com/console/signup),
   type *organization* (needs a D-U-N-S number for ProGeo Monitoring GmbH, 25 USD, verification
   can take a few days). The same account serves manuSensor.
2. **Upload keystore** (once, see the [main README](../README.md#release-google-play)). Keep it and its password in the
   password manager. If it is lost, Google can reset the upload key (Play App Signing), the app
   itself is not lost.
3. **Create the app** (Play Console → Create app): name `ProGeo LUA Flasher` (see [listing.md](listing.md)),
   default language English (United States), app, free.
4. **Testers:** Test and release → Testing → Internal testing → Testers → create an email list
   (e.g. `ProGeo technicians`) with the testers' Google accounts → save. Copy the **opt-in link**
   shown there.
5. **Build and upload:**
   ```sh
   ./gradlew :app:bundleRelease   # app/build/outputs/bundle/release/app-release.aab
   ```
   Internal testing → Create new release → accept **Play App Signing** (first time only) → upload
   `app-release.aab` → release name e.g. `0.1.0 (1)` → release notes → Save → Review release →
   Start rollout to internal testing.
6. **App content:** The dashboard lists the declarations the Play Console still wants. Have these
   ready:
   - Foreground service permissions: [foreground-service-declaration.md](foreground-service-declaration.md)
   - App access: the app needs a ProGeo login. For internal testing nobody from Google logs in;
     if the Console asks anyway, give it a test account without customer data.
   - Privacy policy URL, if asked: publish [privacy-policy.en.md](privacy-policy.en.md) after legal review,
     e.g. on progeo.com.
   - Target audience: 18 and older. Ads: none.
7. **Invite:** send the opt-in link to the testers. Each one opens it on the phone (or in a browser
   with the same Google account), taps *Become a tester* and then installs the app from the Play
   Store link shown there.

## Updates

1. Raise `versionCode` (and `versionName`) in [app/build.gradle.kts](../app/build.gradle.kts). Play rejects a
   bundle whose `versionCode` it already has. The release channels compare their `min_app_version`
   with it, so count up by one.
2. `./gradlew :app:bundleRelease`
3. Internal testing → Create new release → upload → roll out. The testers' phones update
   automatically (or under Play Store → Manage apps).

Once a year Google raises the minimum `targetSdk`. The Play Console shows the deadline.

## Later: more than 100 users

Move the release to **closed testing** (email lists or Google Groups, no limit) or production. Both
need Google's review, the Data safety form, the content rating questionnaire and a store listing with
graphics ([listing.md](listing.md)).

## Sources

- [Set up an open, closed, or internal test – Play Console Help](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en)
- [Use Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en)
- [Data safety section](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)
- [Foreground service declaration](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en)
- [Required information to create a Play Console developer account](https://support.google.com/googleplay/android-developer/answer/13628312?hl=en)
