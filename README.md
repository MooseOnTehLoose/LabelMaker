Label Maker for Android
=======================

Designs labels on an Android phone: text, barcodes, emoji, and numbered
series such as serial numbers that count up with each label. It sends the
finished labels to [ZPL Label Print](https://github.com/MooseOnTehLoose/ZplLabelPrint),
which prints them on a ZPL label printer.

**Status: early development.** The app currently shows a sample barcode.


Planned
-------

- Common label sizes (4x6, 4x3, 4x2, 4x1, 2x1, 2.25x1.25 in) and custom
  sizes.
- Text, with automatic shrink-to-fit.
- Barcodes: Code 128, Code 39, EAN-13, UPC-A, QR code and Data Matrix,
  drawn in whole printer dots so they scan reliably.
- Emoji, shown in black and white as a thermal printer prints them.
- Numbered series: prefix, suffix, first number, step, zero padding,
  counting up or down, and carrying on from the last print.
- Scanning an existing barcode with the camera, to reprint it or carry on
  its numbering. Reading is done on the phone by ZXing; nothing is uploaded.
- A preview of every label before printing.


How it works with ZPL Label Print
---------------------------------

Label Maker never talks to the printer. It renders each label at the exact
label size and the printer's resolution into a PDF, one page per label,
and hands that to ZPL Label Print, which previews, checks the printer and
prints. The two apps are separate because Label Maker will do much more
than printing.


Building
--------

You need a JDK (17 or later) and the Android SDK (platform 36).

    echo "sdk.dir=$HOME/Android/Sdk" > local.properties
    ./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
    ./gradlew testDebugUnitTest    # unit tests

Requires Android 11 or later.

Release builds (`./gradlew assembleRelease`) are signed with the key
described in `~/Android/keys/labelmaker-release.properties` (or the file
given with `-Plabelmaker.signing=<file>`), which holds `storeFile`,
`storePassword`, `keyAlias` and `keyPassword`, or in the environment
variables `LABELMAKER_STORE_FILE`, `LABELMAKER_STORE_PASSWORD`,
`LABELMAKER_KEY_ALIAS` and `LABELMAKER_KEY_PASSWORD`. Without either they're
built unsigned.

Releases are built by GitHub (`.github/workflows/release.yml`). Set
`versionName` and `versionCode`, commit and push, then push a tag with the
release notes as its message:

    git tag -a v0.1.0-alpha.1 --cleanup=verbatim -F notes.md
    git push origin v0.1.0-alpha.1

The workflow checks that the tag matches `versionName`, runs the tests,
signs the APK with the key kept in the repository's `release` environment
secrets (which only `v*` tags can use), checks that it's signed with the
release certificate, and publishes it. Tags with a `-` (such as
`-alpha.1`) are published as pre-releases.


License
-------

Apache License 2.0. Barcodes are drawn and read with
[ZXing](https://github.com/zxing/zxing) (Apache License 2.0); see `NOTICE`.
