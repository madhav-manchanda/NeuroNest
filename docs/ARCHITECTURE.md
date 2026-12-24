# Implementation

MainActivity owns Compose state, permission requests, search and allowlisted settings actions. It queries launchable activities and starts explicit components. Search uses a debounce and background work. It returns 60 results at a time.

Refraction draws the same procedural scene in root coordinates for the background and each control. The rounded rectangle distance and its gradient determine the refraction direction. Each control owns its shader. Compose clips and disposes list items as they scroll.

Library uses Android SQLite FTS4 for catalog storage. Prefix MATCH queries search the catalog. A separate passages table holds indexed document blocks with line, page, header and source references. A single executor compares provider stamps on refresh and skips extraction on unchanged items. A generation counter stops superseded scans. Refresh runs at foreground entry and via an hourly JobScheduler job when battery permits. Android can defer jobs. Contact and calendar records use provider URIs. Document grants are read only. OCR uses the bundled ML Kit Latin recognizer.

SearchWidget uses RemoteViews and immutable PendingIntents. It exposes only fixed tabs. No indexed records are displayed outside the app.

Web.kt handles debounced suggestions and the Android WebView. No JavaScript bridge to device data is provided.

## Document retrieval in 1.5

Models.kt runs quantized MiniLM embeddings and DistilBERT span extraction using ONNX Runtime CPU. The tokenizers use the matching WordPiece vocabularies. The cache holds up to 3000 normalized vectors in process memory with hashed keys. Clearing the catalog evicts it. Search reads bounded candidate blocks from the local passage index. It skips vector inference when a structured answer is available or when the user asks for a roll number. Source preview may reopen a selected PDF. Model input is bounded to protect memory and responsiveness. Meaning.kt considers up to 240 initial chunks and 120 additional keyword matches. A notice appears if sampling is applied. Direct matches retain priority and the document reader stops at 100 direct matches. Similarity thresholds are heuristics. Links join two different file URIs using a capitalized name or alphanumeric ID, rerank against the reformulated question, and expose both sources. This works best with English, distinct entity names, and short passages.
