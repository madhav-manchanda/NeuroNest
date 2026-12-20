# Architecture

This document describes the planned architecture for the Universal Search Android application. It is an initial direction, not a final implementation contract.

## Platform

- **Native Kotlin Android application.** Built as a native Android app using Kotlin as the primary language.
- **Launcher:** Keep Samsung One UI Home as the default launcher. The app integrates via widgets and deep links rather than replacing the launcher.

## UI Layer

- **Jetpack Compose** for all UI surfaces.
- **Jetpack Glance** for configurable home-screen widgets (search bar, action shortcuts, result previews).

## Architecture Pattern

- **MVVM / Clean Architecture** with clear separation between UI, domain, and data layers.
- ViewModels expose state via reactive streams; use cases encapsulate business logic; repositories abstract data sources.

## Data and Search Index

- **Room / SQLite with FTS5** as the canonical local full-text search index.
- **Android AppSearch** as an optional supplementary indexing layer where it adds value.
- **MediaStore** and **Storage Access Framework (SAF)** for file and media access, governed by Android permissions and user-selected sources.
- **Contacts and Calendar providers** accessed via ContentResolver with runtime permissions (READ_CONTACTS, READ_CALENDAR).

## AI and Processing

- **On-device OCR** (e.g., ML Kit Text Recognition) for extracting text from images.
- **On-device embeddings** for semantic search where the device supports it.
- **Optional Gemini AI and web search** — enabled only with explicit user consent via settings. No cloud transmission of local content without opt-in.

## Action Engine

- A constrained **Action Engine** that executes device actions (e.g., open app, toggle settings, send message).
- **Allowlisted operations only** — no arbitrary shell execution.
- **Permission checks** before invoking any action.
- **User confirmation** required before sensitive or consequential actions.

## Background Indexing

- **WorkManager** for incremental, periodic background indexing.
- Indexing is controllable: users can pause, rebuild, or clear the local index.

## Privacy Principles

- Privacy-first: all indexed data stays on-device by default.
- Request only the permissions needed for an enabled feature.
- Make data sources and indexing status visible and controllable.
- Do not send local content to a cloud service without explicit user opt-in.
- Treat external content and AI output as untrusted input.
- Require confirmation for sensitive or consequential device actions.
- Provide a way to pause indexing and clear locally stored index data.
