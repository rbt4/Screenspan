# ScreenSpan

Point a projector at your screen from any angle. ScreenSpan straightens the movie to fit the screen, then fills the wall around it with matching light and colour.

It runs on an Android phone and a Google TV or Chromecast. The phone takes one photo of the room to work out where the screen is.

**[Test build](https://github.com/rbt4/Screenspan/releases)** · [Setup](#setup) · [Limits](#limits)

![Before: a projector at an angle throws a crooked picture. After: the movie fits the screen and matching light fills the wall. Illustration.](docs/preview.svg)

> **Experimental.** The published test build is 0.1. The source here is 0.3 and has more features, but has not been fully tested on real projectors.

## Setup

1. Turn off the projector's automatic keystone and screen fitting, and leave them off.
2. Install the same ScreenSpan app on the phone and the TV, on the same Wi-Fi.
3. Open ScreenSpan on both. On the phone, tap **Smart Scan** and take one photo showing the whole beam and the screen.
4. Check the outline. Drag the corners if it is off.

The TV remembers this until the projector or screen moves.

## Watching

Leave ScreenSpan open on the TV. In Stremio on the phone, start something and choose **ScreenSpan** as the external player. The phone finds the TV and sends it over.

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
- Smart Scan depends on room light and a visible screen edge.
- Some video formats, protected streams and subtitles may not work.
- Subtitles are not straightened yet.

## Privacy

Everything stays on your home network. The calibration photo is deleted after it is measured. The phone only accepts control requests from its paired TV, and only relays the stream you chose.

## For developers

You need JDK 17, Android SDK 36 and Gradle 9.5:

```sh
gradle test :app:assembleRelease
```

This signs the app with a public test key. [How calibration works](docs/SMART_SCAN.md) · [releasing](docs/RELEASING.md)

## License

[MIT](LICENSE). Third-party components keep their own licenses.

If you like it, you can [buy it a coffee on Ko-fi](https://ko-fi.com/rbt4dev).
