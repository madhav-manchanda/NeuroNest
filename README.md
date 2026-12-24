<div align="center">

# 🧠 NeuroNest

**Your private, on-device universal search, Mind Space, smart ticket vault, and automation hub for Android.**

[![Latest Release](https://img.shields.io/github/v/release/madhav-manchanda/NeuroNest?style=for-the-badge&color=22f565&labelColor=0e0c0b)](https://github.com/madhav-manchanda/NeuroNest/releases/latest)
[![Signed Release CI](https://img.shields.io/github/actions/workflow/status/madhav-manchanda/NeuroNest/release.yml?style=for-the-badge&label=Release%20CI&labelColor=0e0c0b)](https://github.com/madhav-manchanda/NeuroNest/actions/workflows/release.yml)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=0e0c0b)](#installation)
[![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=0e0c0b)](#tech-stack)
[![License: MIT](https://img.shields.io/badge/License-MIT-faf5ef?style=for-the-badge&labelColor=0e0c0b)](LICENSE)

[**Download Latest APK**](https://github.com/madhav-manchanda/NeuroNest/releases/latest) · [**Release Notes**](https://github.com/madhav-manchanda/NeuroNest/releases) · [**Architecture**](docs/ARCHITECTURE.md) · [**Report a Bug**](https://github.com/madhav-manchanda/NeuroNest/issues)

</div>

---

## Why NeuroNest?

Modern phones scatter your life across dozens of apps, PDFs, screenshots, emails, and bookmarks. **NeuroNest** brings everything together into one fast, local-first Spotlight deck with bundled on-device AI — no subscription, no cloud document uploads, and no API keys required.

## ✨ Features

| Feature | What it does |
| :--- | :--- |
| **Spotlight Universal Search** | Search installed apps, system settings, **Contacts** (phone & email with one-tap Call/Email), **Calendar** events, media, and chosen folders in one unified deck. |
| **On-Device AI Document Q&A** | Ask natural-language questions (e.g. *"madhav roll number"* or *"where does X train?"*) across PDFs, DOCX, XLSX, CSV/TSV, text files, and photos. Combines persistent FTS4 indexing, ML Kit OCR, quantized `all-MiniLM-L6-v2` embeddings, and `DistilBERT SQuAD` extractive answers — even linking facts across two separate documents. |
| **Mind Space** | Save photos, documents (up to 150 MB), or web links with AI-generated titles & summaries. Photos render with depth-effect previews; links fetch titles, clean descriptions, and preview images (with YouTube, GitHub, Reddit, Wikipedia, and product-page support). |
| **Smart Tickets Vault** | Import train, flight, bus, movie, or event tickets from images, PDFs, text, or links. Automatically extracts PNR, routes, seats, timings, and fare into structured boarding-pass cards with a pinch-zoom original viewer and live train/flight/bus status links. |
| **Reminders & Auto-Send** | Exact-alarm reminders with **Medicine**, **Birthday**, and **Occasion** templates and recurring schedules. Optional, strictly opt-in `AccessibilityService` can open WhatsApp, SMS, or Email and send your scheduled message automatically. |
| **Home Screen Widget & Voice** | Floating Spotlight overlay over your launcher with a dedicated **Mic** button for voice search and a customizable quick-launch shortcut. Pin up to two files directly on the home deck. |
| **Optical Glass UI** | Custom Jetpack Compose deck featuring spring-physics navigation, Android 13+ AGSL `RuntimeShader` lens refraction with chromatic dispersion, and per-icon motion (clean translucent fallback on Android 8–12). |
| **Built-In Update Checker** | Checks GitHub Releases in the background and notifies you whenever a newer signed NeuroNest release is available (toggleable under **Settings → Updates**). |

---

## 📥 Installation

1. Open [**Releases → Latest**](https://github.com/madhav-manchanda/NeuroNest/releases/latest) on your Android device (Android 8.0 / API 26 or newer).
2. Download `NeuroNest-v*.apk`.
3. *(Optional)* Verify the file integrity against the attached `SHA256SUMS.txt`.
4. Install the APK (allow *Install unknown apps* for your browser/file manager if prompted).
5. Open **NeuroNest → Settings** to pick which folders, permissions, and update preferences to enable.

> **Updating:** NeuroNest notifies you when a new release is published on GitHub. Always install a release signed with the same key to update in place without losing your local index, Mind Space items, tickets, or reminders.

> **Auto-Send Note:** If you enable the optional auto-send feature for a reminder, turn on **NeuroNest Auto-Send** in Android Accessibility settings. If the target messaging or email app is locked behind a fingerprint/PIN app lock, disable that app lock for auto-send to complete.

---

## 🔒 Privacy & Permissions

All indexing, OCR, embeddings, Q&A, Mind Space storage, tickets, and reminders stay **on your device** in private Android storage. Nothing is uploaded for AI processing.

| Permission | Why it is requested |
| :--- | :--- |
| `INTERNET` & `ACCESS_NETWORK_STATE` | Optional web search, link preview fetching in Mind Space, live ticket status links, and background GitHub release checks (`UpdateJob`). |
| `READ_CONTACTS` / `READ_CALENDAR` | Live search across contacts and calendar events (with Call/Email/Open actions). |
| `READ_MEDIA_*` / `MANAGE_EXTERNAL_STORAGE` *(optional)* | Indexing local documents, PDFs, and photo OCR. You can also restrict access to chosen folders via Android's system picker. |
| `POST_NOTIFICATIONS` / `SCHEDULE_EXACT_ALARM` | Timely reminder notifications and app update alerts. |
| `RECEIVE_BOOT_COMPLETED` | Restores scheduled reminders and periodic update checks after reboot. |
| `BIND_ACCESSIBILITY_SERVICE` *(optional, user opt-in)* | Only used when you explicitly arm an auto-send reminder action. Never reads unrelated screens. |

---

## 🏗 Tech Stack

- **UI:** Kotlin, Jetpack Compose, Material 3, Android 13+ AGSL `RuntimeShader`
- **On-Device ML & OCR:** [ONNX Runtime Android](https://onnxruntime.ai/) (`all-MiniLM-L6-v2` + `DistilBERT base cased distilled SQuAD`, Apache 2.0), Google ML Kit Text Recognition & Image Labeling
- **Storage & Search:** SQLite with batched WAL transactions & FTS4 full-text indexing, persistent source checkpoints
- **Min / Target SDK:** Android 8.0 (`minSdk 26`) → Android 15 (`targetSdk 35`)

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/TESTING.md](docs/TESTING.md) for deeper technical notes.

---

## 🛠 Build from Source

**Prerequisites:** JDK 17 and Android SDK 35 (`ANDROID_HOME` or `local.properties` configured).

```bash
git clone https://github.com/madhav-manchanda/NeuroNest.git
cd NeuroNest

# Run unit tests & build debug APK
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Windows PowerShell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

To build a **signed release APK** locally, set the signing environment variables:

```bash
export SIGNING_STORE_FILE=/path/to/release.keystore
export SIGNING_STORE_PASSWORD=your_store_password
export SIGNING_KEY_ALIAS=your_key_alias
export SIGNING_KEY_PASSWORD=your_key_password

./gradlew :app:assembleRelease
```

---

## 🚀 Automated Signed Releases (GitHub Actions)

This repository includes [`.github/workflows/release.yml`](.github/workflows/release.yml), which automatically tests, builds a **signed release APK**, verifies the signature, generates a `SHA256SUMS.txt`, builds categorized changelog notes from git commits, and publishes a **GitHub Release** whenever a `v*` tag is pushed.

### 1. One-time Secrets Setup

Go to **Repository → Settings → Secrets and variables → Actions** and add these four secrets:

| Secret | Value |
| :--- | :--- |
| `KEYSTORE_BASE64` | Base64-encoded release keystore (`.jks` or `.p12`) |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Signing key alias |
| `KEY_PASSWORD` | Key password |

Encode your keystore to base64:

```powershell
# Windows PowerShell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("path\to\release.p12")) | Set-Clipboard
```

```bash
# macOS / Linux
base64 -w 0 path/to/release.p12
```

### 2. Cut a New Release

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` (e.g., `versionCode = 9`, `versionName = "1.8"`).
2. Commit using [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `perf:`, `docs:`) so release notes auto-group cleanly under **Added**, **Fixed**, and **Improved & Changed**.
3. Tag and push:

```bash
git tag v1.8
git push origin main --tags
```

GitHub Actions handles the rest and creates the release at `releases/tag/v1.8`. You can also trigger it manually from **Actions → Signed Release → Run workflow**.

> **Security:** Never commit keystores (`.jks`, `.keystore`, `.p12`), `key.properties`, or `.signing/` to Git — all of these are already listed in `.gitignore`.

---

## ⚠️ Scope & Known Limitations

- Initial OCR and indexing on very large photo/document libraries can take time; subsequent refreshes skip unchanged sources.
- Always double-check AI-extracted answers, roll numbers, and ticket details against the original document or carrier ticket.
- Bundled ONNX models increase APK size.
- Complex scanned layouts, password-protected PDFs, or CAPTCHA-protected web pages may require manual entry.

---

## 🤝 Contributing

Contributions, bug reports, and feature ideas are welcome!

1. Fork the repository and create a feature branch (`git checkout -b feat/my-feature`).
2. Keep changes focused and run `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
3. Open a Pull Request describing the change and how you tested it.

## 📄 License & Credits

Released under the [MIT License](LICENSE) — © 2026 Madhav Manchanda and NeuroNest contributors.

Bundled model weights and licenses (see `app/src/main/assets/MODELS.txt`):
- [`sentence-transformers/all-MiniLM-L6-v2`](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2) — Apache 2.0
- [`Xenova/distilbert-base-cased-distilled-squad`](https://huggingface.co/Xenova/distilbert-base-cased-distilled-squad) — Apache 2.0
- [ONNX Runtime Android](https://onnxruntime.ai/) — MIT License (Microsoft Corporation)
- Fonts: Doto & Instrument Sans — SIL Open Font License
