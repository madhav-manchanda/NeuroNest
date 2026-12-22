# Universal Search for Android

[Download the signed Android APK](https://github.com/madhav-manchanda/universal-search-android/releases/latest/download/Universal-Search.apk) · [Release notes](https://github.com/madhav-manchanda/universal-search-android/releases/latest)

Search installed launcher apps, settings, contacts, calendar entries, media and chosen folders. Android 8 or newer. The native glass effect uses Android 13 RuntimeShader with a static background, touch lighting, magnification, edge displacement and separate RGB samples. Older devices use a translucent gradient. The launcher stays in place.

## Document questions

Ask in All or Files. For short keywords in All, tap Search inside files. Search first checks labels, tables and text, then compares passage embeddings with the question. A local extractive model can highlight a likely answer from the original wording. When two documents share a distinctive name or ID, the app can use it to look for the requested fact in the second one. Both passages are shown for verification. Try asking where a person trains when one document identifies their team and a second document lists practice venues.

These models run locally without a paid API. Web searches and online Web suggestions remain separate. The model files increase installation size. Initial inference and OCR may take time. The app labels predictions as possible answers because similar names, paraphrases, and ambiguous records can produce incorrect results. It does not perform arbitrary calculations or unlimited multi-step reasoning.

## Roll number lookup

Type "roll number of Madhav" or "Madhav Kumar roll no" in All or Files. The local matcher reads shared MediaStore documents and indexed folder grants. It checks labeled records and simple tables, shows competing matches, and offers an in-app excerpt. PDF pages are read with local OCR. Enable photo text to include images. The Web tab still submits queries to Google.

Supports UTF-8 text, simple CSV/TSV, DOCX, XLSX, PDF and optional photos. Limits include 8 million characters per text file, 4096 characters per line, 60 PDF pages, 24 MB of decompressed Office data across passes, 16 megapixels per photo and 100 matches. Complex layouts, encrypted files, OCR errors and unsupported formats can lead to missing or inaccurate results. Verify against the original. These live checks run separately from background indexing.

## Use

Open Sources to enable individual providers. Add folders through Android's system picker. Text files contribute up to 16,384 characters. Optional Latin-script OCR reads up to 8,000 characters from each eligible photo (up to 15 MB and 16 megapixels). Allow indexing to finish before searching. The local catalog contains names, metadata and extracted text in private Android storage. Clear erases the catalog and pauses updates. Pausing alone keeps the existing catalog. Resume or rebuild to update again.

To add the widget, long press the home screen, open Widgets and choose Universal Search. The shortcut selection in Sources applies to all widget instances. Tap Search to focus the input. Scroll the category row horizontally for more filters.

Settings shortcuts require confirmation and open Android's own controls. Select Web to see Google suggestions while typing and read results inside the app. Sources can turn off online suggestions. The All tab offers Search the web after you type. Web search sends your query to Google. The app now has INTERNET permission. The web view allows JavaScript, uses HTTPS, blocks file and content access, and disables third-party cookies. It is not a private browsing mode.

On Android 11 and above Files offers optional all-files access through Android settings. This grants broad read and write access. The index uses MediaStore for shared files, which may omit hidden or unindexed items. Use the folder picker for specific document trees. Other apps' private storage is excluded.

## Build

Use JDK 17 and Android SDK 35. Configure ANDROID_HOME or local.properties. Run `./gradlew :app:assembleDebug` or `gradlew.bat :app:assembleDebug`. The release checks are `:app:assembleRelease :app:lintRelease`. Release output from Gradle requires signing. Private signing material is excluded. Use the signed release APK for updates to an existing release installation.

## Scope

The current matcher normalizes accents and case, supports substring and multiword queries, and recognizes settings aliases such as brightness, wifi and volume. It does not include an integrated AI chat client, full PDF parsing, or live result previews on the widget. On large libraries an initial scan can be slow. A source that becomes unavailable may require granting access again and rebuilding.

See [architecture](docs/ARCHITECTURE.md) and [device checks](docs/TESTING.md).
