# Cutouts and stickers

```
photo ─► SubjectSegmenter ─► Mask ─► MaskEditor (tap, paint, erase) ─► Cutter ─► StickerContent ─► StickerStyler
```

The editor only knows `SubjectSegmenter` (`core/imaging`). Which engine is behind it is decided in one place per
platform, where `PlatformServices.segmenter` is set. Nothing loads until the first cutout; models are released 45 s
after the last one, or when memory runs low. If an engine fails, the brushes still do everything.

| Platform | Engine | Notes |
|---|---|---|
| Android | `segmentation/magic-touch`: Magic Touch v2 and EfficientDet-Lite2 on MediaPipe | Adapted from CutOut, which is not modified or depended on. Adds about 60 MB to the app. arm64 only. |
| iOS | `VisionSegmenter`: Apple Vision, iOS 17 | A tap chooses among the objects Vision found; it cannot cut an arbitrary part. Does not run in the simulator. |

Models are downloaded at build time (or copied from `../CutOut` if it is there) and checked by SHA-256.
Licences: `licenses/Models.txt`. MediaPipe's notice for its native code is copied into the app by `extractNotice`.

## What a sticker stores

Three assets: the original photo, the mask (lossless) and the finished cutout. The style is only a description, so
restyling and re-cutting never lose quality. Styled pictures are files in `assets/derivatives` that can be deleted at any
time. Photos are cut at up to 1600 px on the longer side.

**Exports:** the cutout file holds nothing of the background, but the photo and the mask beside it do. `PieceExporter`
therefore reads only the finished picture. Any other export must leave both out by default too.

## Memory

Edge refinement works at 640 px at most and undo steps are run-length encoded, so cutting fits in a 48 MB heap. Test
changes here on an Android 10 emulator, which has that limit.

## MediaPipe traps

- It adds `INTERNET` and uploads usage statistics. `androidApp`'s manifest removes its uploader, because builds that
  share by link need `INTERNET`. Logcat then says `Transport backend 'cct' is not registered`. CI checks this with `check-apk.sh`.
- In minified builds nothing loads unless `com.google.common.flogger` is kept (`consumer-rules.pro`). Debug builds do not
  show this, so test cutouts in a release build.
