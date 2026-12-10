# Light Meter

A light meter tool for the Light Phone III, built with the [Light SDK](https://github.com/lightphone/light-sdk).

<img height="480" alt="Aperture priority, center metering, auto-exposure searching" src="https://github.com/user-attachments/assets/82be5215-fb14-4595-b706-d431c3b89d40" />
<img height="480" alt="Shutter priority, spot metering, auto-exposure converged, metering  locked" src="https://github.com/user-attachments/assets/f895d54f-f43f-4723-9eb3-ae44434402ba" />
<img height="480" alt="Settings" src="https://github.com/user-attachments/assets/22f6a634-9a27-4162-9773-6d03f1d4957c" />

https://github.com/user-attachments/assets/b8047640-a064-47bb-8dfd-59d1c9f12ed5

Point the camera at your subject and it gives you the exposure to set on a film camera:

- **Aperture or shutter priority.** You set ISO and either the aperture or the shutter speed. The meter works out the other one.
- **Tuner readout.** The computed aperture/shutter value is shown on a sliding scale, with the nearest standard value shown large.
- **Metering modes.** Center (half the frame), spot (a tenth of it) or the full frame.
- **Lock.** Holds the reading and freezes the preview. The camera is turned off while locked to save power.
- **EV** at the chosen ISO, shown beside the preview.

## Disclaimer: Camera support in the SDK

As of Dec 9, 2026, tools can't use the camera directly, and the Light SDK only exposes it through its QR code scanner. So this repo adds a camera component to the SDK:

- [`LightCameraPreview`](sdk/ui/src/main/kotlin/com/thelightphone/sdk/ui/LightCamera.kt) (`sdk/ui`): a camera preview that reports what the camera's auto-exposure chose (exposure time, aperture, ISO), with an adjustable centre metering area, and takes photos.
- [`LightCamera`](sdk/client/src/main/kotlin/com/thelightphone/sdk/LightClientUiUtils.kt) (`sdk/client`): the tool-facing wrapper that handles the camera permission.

Light's build server compiles tools against the released SDK, so the tool can't be submitted to the Light Tool Library until something like this exists upstream. These SDK changes are proposed in [lightphone/light-sdk#423](https://github.com/lightphone/light-sdk/pull/423). See [lightphone/light-sdk#256](https://github.com/lightphone/light-sdk/issues/256) for the discussion about camera access for tools.

Everything outside `tool/` and those two files is the Light SDK as released (0.4.2).

## Camera correction

The meter reads the camera's own auto-exposure, which on the Light Phone III comes out darker than other light meters. It could be that the camera might report raw sensor gain rather than calibrated ISO.

The settings screen has a camera correction that's added to every reading. It can be adjusted from −5 to +5 stops and defaults to +3 stops. The default is a rough estimate, in lieu of better calibration or technical information about the camera from the Light team. See [lightphone/light-sdk#424](https://github.com/lightphone/light-sdk/issues/424) for the question to the Light team.

## Building

Use JDK 17, then:

```
./gradlew :tool:assembleDebug
```

The APK is in `tool/build/outputs/apk/debug/`. To install it on a phone, see the SDK's [sideloading guide](docs/sideloading/README.md). For the LightOS emulator, switch `serverPackage` in [`tool/lighttool.toml`](tool/lighttool.toml) and build with `-DlightSdk.allowAltServerPackage=true`.

Builds are signed with the SDK's shared development key, or with your own key if `lightTool.keystore`, `lightTool.keystorePassword` and `lightTool.keyAlias` are set in `local.properties`.

## License

MIT, like the Light SDK. See [LICENSE](LICENSE).
