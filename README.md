Label Maker for Android
=======================

Designs labels on an Android phone: text, barcodes, emoji, and numbered
series such as serial numbers that count up with each label. It sends the
finished labels to [ZPL Label Print](https://github.com/MooseOnTehLoose/ZplLabelPrint),
which prints them on a ZPL label printer.

**Status: early development.** You can design labels and print them
through ZPL Label Print:

- **Label sizes**: 4x2, 4x1, 4x3, 4x6, 2x1, 2.25x1.25, 3x1 and 3x2 in, or
  a custom size. Changing the size scales everything on the label.
- **Text**, made as large as fits its box, bold or not, left, centered or
  right.
- **Barcodes**: Code 128, Code 39, EAN-13, UPC-A, QR code and Data Matrix,
  drawn by ZXing in whole printer dots, with quiet zones, so they scan.
  A barcode that can't hold its data, or can't fit its box, is crossed out
  and explained.
- **QR codes** for what phones do something with when they scan them: a
  link, a Wi-Fi network to join, a contact to save, an email, a phone
  number or a text message, each filled in through its own form (or plain
  text). Choose how much damage the code survives (error correction, from
  7% to 30%); higher needs a bigger code.
- **Emoji**, printed in shades of black as the printer prints them.
- **Numbered series**: put `{n}` in any text or barcode (`A-{n}`), then
  choose the first number, how many labels, the step and the digits
  (`0042`), counting up or down. After printing, the next series carries on
  from the last number, which you can undo. `{date}` prints today's date.
- **Arranging**: new things go in free space on the label (made smaller
  if need be), lined up with what's there. Tap to select, drag to move,
  drag the corner to resize, tap again to edit.
- **Printer**: choose one of the printers saved in ZPL Label Print. Labels
  are laid out for its resolution (barcodes in whole dots), you're told if
  it has a different label size loaded, and printing goes to it. Without
  ZPL Label Print, choose 203, 300 or 600 dpi instead.
- **Print** hands the labels to ZPL Label Print, which previews them
  before printing, or **Share as PDF** sends them to any app. If some
  labels of a series can't be drawn in full (a number too long for its
  barcode, say), you're told which before printing.
- **Updates**: once a day the app asks GitHub whether there's a newer
  release and offers to download it (or skip that version). Nothing about
  you or your phone is sent. Turn it off, or check now, from the menu.
  On a pre-release you're offered newer pre-releases; on a stable release,
  only stable ones.

Planned next: scanning an existing barcode with the camera, saved
templates, and more text options.


How it works with ZPL Label Print
---------------------------------

Label Maker never talks to the printer. It draws each label into a PDF,
one page per label at exactly the label's size, and hands it to ZPL Label
Print, which previews, checks the printer and prints. Label Maker reads
ZPL Label Print's saved printers (names, resolutions and label sizes) to
lay labels out for the chosen one. You need ZPL Label Print 0.1.0-beta.4
or later. The two apps are separate because Label Maker will do much more
than printing.


Building
--------

You need a JDK (17 or later) and the Android SDK (platform 36).

    echo "sdk.dir=$HOME/Android/Sdk" > local.properties
    ./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
    ./gradlew testDebugUnitTest    # unit tests
    ./gradlew connectedDebugAndroidTest  # on a device or emulator: labels are drawn, printed to PDF and scanned back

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
