# Al-Raqib

A personal Android accountability app: a local DNS filter for the phone you use every day. It holds a blocklist on the device, shows a reminder when you reach a site you chose to block, and keeps the setup steps in one place.

It does not record browsing history and sends no analytics. The filter works on hostnames; it is not a full content filter and not a parental-control product.

## Technical

- Kotlin, native Android Views with a Material 3-style treatment. No third-party UI framework.
- `minSdk` 34 (Android 14), `targetSdk` and `compileSdk` 36.
- `applicationId` `org.alraqib`, version 1.2.1 (`versionCode` 11).
- A local VPN service filters DNS against an embedded blocklist (262,008 domains in 1.2.1) plus lists you add or import.
- The Accessibility service is used only to show the reminder over the current app. Filtering works without it.
- Device admin is optional. The app requests no permission it does not use, and the only network use is blocklist downloads you start yourself.

## Build

Open the project in Android Studio (JDK 17), or from the terminal:

```sh
./gradlew assembleDebug
```

Release builds need your own signing key; none is included in this repository.

## Docs

`README.md` (Arabic) covers installation, the first-run setup order, and what each counter on the dashboard means.
