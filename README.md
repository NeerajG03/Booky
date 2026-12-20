<img src="design/lullaby/A-float.svg" width="112" alt="Booky, a sleepy book with floating headphones">

# Booky

An Android reader for your EPUBs and audiobooks. Read a chapter, listen to your recording, or follow the words as they're spoken. Try the included Alice in Wonderland sample before importing a book.

**[Download Booky for Android](https://github.com/NeerajG03/Booky/releases/latest/download/Booky.apk)** · [Releases and checksums](https://github.com/NeerajG03/Booky/releases) · [Build status](https://github.com/NeerajG03/Booky/actions/workflows/release.yml)

## Install and update

Use a phone or tablet running Android 9 or later with a 64-bit ARM operating system (arm64-v8a). Allow room for the roughly 195 MB download, unpacked models and imported media. Some system voices require a compatible device.

1. Open the download link in your phone browser. Open Booky.apk and approve installation if prompted. Android may ask you to allow installs from that browser.
2. Open **Import** in the library. Choose a DRM-free EPUB, an MP3 or M4B audiobook, or both. For read-along, use an English recording that matches the text. Initial matching takes time. Word positions are estimates.
3. Booky checks GitHub when the library opens, at most daily by default. Tap **Update available**, download the APK, then open it and confirm the update. For a manual check or to disable checks, go to **Library → ⋯ → App updates**.

Public releases share a signing key and update in place. If Android reports a signature conflict with a development build, keep your existing install. Uninstalling can erase your library and progress. Debug builds and independently signed forks use different keys.

## Privacy

Booky stores your imports, groups, reading progress and timing data on your device. Local alignment and bundled voices run on the device. Optional cloud narration sends the text being narrated to OpenAI using your own API key and may incur charges. System speech engines are governed by their own settings. GitHub receives normal network request information during update checks and downloads. Update checks include no library contents or account ID.

## Build

Use JDK 21, Android SDK platform 34, build tools 34.0.0 and 36.0.0, Bash, curl, shasum, zip, unzip and tar with bzip2 support. Set JAVA_HOME and ANDROID_HOME. From the repository root run

```sh
bash build.sh --deps-only
bash test.sh
bash build.sh
```

The debug APK is written to Booky.apk. The first build downloads models, the Gradle distribution and Android dependencies. See [third-party notices](THIRD_PARTY.md).

## Releases

Pull requests build and test without signing credentials. Pushes to main and manual runs on main build a release. A separate GitHub Actions job in the signing environment signs the APK, verifies the [certificate SHA-256](updates/release-cert.sha256) and publishes the APK and checksum for the current main commit. Workflow run N produces version 1.N with Android version code N+1. Gaps are expected. Keep this workflow's run sequence when maintaining the release channel.

To check a download, run `sha256sum -c Booky.apk.sha256` alongside both downloaded files. Use Android SDK `apksigner verify --print-certs Booky.apk` to compare the signer with the pinned fingerprint.
