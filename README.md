# Universal Search Android

A local-first AI-powered Android universal search and device control application with configurable widgets.

## Vision

Universal Search Android aims to provide one fast, consistent entry point for finding information and performing useful actions across an Android device. The experience is designed to work locally by default, with optional AI and web capabilities that the user can explicitly enable.

## Planned capabilities

- Search across indexed on-device content from a single interface.
- Configurable home-screen search and action widgets.
- Search files and media, with access governed by Android permissions and user-selected sources.
- Optional integrations for contacts, calendar data, and other supported device content.
- Local text extraction and semantic search where supported by the device.
- Optional AI-assisted queries and web search, controlled by explicit user settings.
- Safe device actions with clear permission boundaries and confirmation for sensitive operations.
- Incremental background indexing with controls to pause, rebuild, or clear the local index.

## Initial architecture direction

- **Platform:** Native Android, Kotlin, Jetpack Compose.
- **Widgets:** Jetpack Glance.
- **Architecture:** MVVM with clear separation between UI, domain, and data layers.
- **Local storage and search:** Room/SQLite with FTS5 as the initial canonical local index; evaluate Android AppSearch where it adds value.
- **Device data:** MediaStore, Storage Access Framework, and Android platform providers, subject to permissions and user consent.
- **Background work:** WorkManager for incremental indexing.
- **AI:** Local OCR/embedding capabilities where practical; optional cloud AI providers behind explicit opt-in.
- **Actions:** A constrained action engine with allowlisted operations, permission checks, and user confirmation where appropriate. No arbitrary shell execution.

This is an initial direction, not a final implementation contract. Architecture decisions will be documented as the project evolves.

## Privacy and security principles

1. Keep indexed data on-device by default.
2. Request only the permissions needed for an enabled feature.
3. Make data sources and indexing status visible and controllable.
4. Do not send local content to a cloud service without explicit user opt-in.
5. Treat external content and AI output as untrusted input.
6. Require confirmation for sensitive or consequential device actions.
7. Provide a way to pause indexing and clear locally stored index data.

## Project status

Planning and repository setup. Application source code has not yet been added.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for details.
