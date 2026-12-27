# ScreenSpan

Point a projector at your screen from any angle. ScreenSpan straightens the movie to fit the screen, then fills the wall around it with matching light and colour.

**[Website](https://rbt4.github.io/Screenspan/)** · **[Download the test version](https://github.com/rbt4/Screenspan/releases)** · [Setup](#setup) · [Limits](#limits)

![Before: a projector at an angle throws a crooked picture. After: the movie fits the screen and matching light fills the wall. Illustration.](docs/preview.svg)

> **Experimental.** The download is version 0.1. The source here is 0.3, which has not been fully tested on real projectors.

## Setup

These steps are for the 0.1 download. The app goes on a Google TV or Chromecast with Google TV; the phone only needs its browser, on the same Wi-Fi.

1. Turn off the projector's automatic keystone and screen fitting, and leave them off.
2. Install ScreenSpan on the TV and open it. It shows a test pattern and a code to scan.
3. Scan the code with the phone and take one photo showing the whole beam and the screen.
4. On the photo, tap the four coloured markers, then the four corners of the screen. Save.
5. In Stremio on the TV, turn on **Always start video in external player** and choose ScreenSpan.

The TV remembers this until the projector or screen moves.

## What 0.3 adds

A phone app that finds the screen for you (Smart Scan), sends a movie from Stremio on the phone to the TV, and updates both devices. Build it from source to try it.

| Effect | Around the screen |
| --- | --- |
| Off | Nothing, just the straightened movie |
| Ambient | Soft colour and motion |
| Cinema Extend | A dim, blurred extension of the picture |
| Panorama | A stronger stretch of the edges |

## Installing on the TV without a computer

- **Wireless debugging:** on the TV, open **Settings → System → About** and press the build number seven times. Turn on **Developer options → Wireless debugging**, pair with an ADB app on the phone, then install the APK.
- **File transfer:** send the APK with an app such as Send Files to TV, then open it on the TV.

## Limits

- The picture around the screen is made from the movie's edges. It is not real ScreenX footage.
- Smart Scan (0.3) depends on room light and a visible screen edge.
- Some video formats, protected streams and subtitles may not work.
- Subtitles are not straightened yet.

## Privacy

The room setup happens on your home network. In 0.3, the calibration photo is deleted after it is measured, and the phone only accepts control requests from its paired TV, and only relays the stream you chose.

## For developers

You need JDK 17, Android SDK 36 and Gradle 9.5:

```sh
gradle test :app:assembleRelease
```

This signs the app with a public test key. [How calibration works](docs/SMART_SCAN.md) · [releasing](docs/RELEASING.md)

## License

[MIT](LICENSE). Third-party components keep their own licenses.

If you like it, [star it on GitHub](https://github.com/rbt4/Screenspan). It helps other people find it.
