# Verify your copy

The official package is **app.mihon.roj**. The latest build is for **Android 8.0+ / ARM64**.

[Download from ROJ](https://github.com/rojbots/Mihon-with-ROJ/releases/latest). Compare the APK against the accompanying checksum and the public signing certificate below. The file checksum changes on every release. The certificate identifies the signing key.

```sh
sha256sum -c Mihon-with-ROJ-26.0.0-arm64.apk.sha256
apksigner verify --verbose --print-certs Mihon-with-ROJ-26.0.0-arm64.apk
```

Expected certificate SHA-256

```text
344fa1f0e0c7d900b39fa2dad905a2097c6ca56eb4c850034237de93cb2cb1ac
```

The installed certificate is visible in More → About. A build signed with a different key cannot update an official installation. Back up important data before changing installations.

## Private reports

Email [91230bot@gmail.com](mailto:91230bot@gmail.com) with the version, Android release and steps to reproduce. Remove keys, passwords, session cookies, private titles and images. Please keep sensitive reports out of public pull requests.
