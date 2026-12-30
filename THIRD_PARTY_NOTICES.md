# Third-Party Notices & Open-Source Attribution

This project builds on or references the following third-party open-source software and components. All rights belong to their respective authors and license holders.

## Bundled / Submodule Source Dependencies
| Component | Source | Pinned Commit / Version | License |
| :--- | :--- | :--- | :--- |
| **Apex Infer** (modular ARM64 + optional Vulkan 1.3 DP4A engine, pure-C ABI) | https://github.com/morlieb/apex-infer | `6e8fcd412c81e467ba39a8ebfa895e6006dbe8f5` (v16) | Apache License 2.0 |

*(Included as a Git submodule at `third_party/apex-infer` — not vendored in duplicate. Run `git submodule update --init --recursive` after cloning.)*

## Android & JVM Libraries
| Library | License |
| :--- | :--- |
| **AndroidX Core / Lifecycle / Activity / Biometric / WorkManager / Security** | Apache License 2.0 |
| **Jetpack Compose & Material 3** | Apache License 2.0 |
| **Kotlin Standard Library & Coroutines** | Apache License 2.0 |
| **PdfBox-Android** (`com.tom-roush:pdfbox-android`) | Apache License 2.0 |
| **JUnit 4** (unit tests) | Eclipse Public License 1.0 |

## External Models (NOT included in this repository)
Curated presets and the live Hugging Face GGUF hub point to externally hosted model repositories (e.g., Nanbeige 4.3 3B, Qwen, Gemma, Llama, Granite, Phi, LFM). Those weights are **not** bundled here and are downloaded directly by the user from Hugging Face under each model's respective license and acceptable-use policy.

## Trademark Disclaimer
All product names, trademarks, and registered trademarks are the property of their respective owners. See [DISCLAIMER.md](DISCLAIMER.md).
