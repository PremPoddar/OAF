# PdfCraft's own viewer in OAF — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** OAF opens PDFs in PdfCraft's own viewer (its bars, sheets, tools and canvas) instead of OAF's hand-written PDF screen, keeping OAF's extra PDF features.

**Architecture:** A new Gradle module `:pdfcraft` builds the vendored PdfCraft Android app (`rust/apps/pdfcraft-android/android`) as a library with the namespace `io.github.artcraftandroid.pdfcraft`, so its `R` class, package names and UniFFI bindings stay as they are. It also builds the Rust engine (`libpdfcraft_android.so`) and the UniFFI Kotlin bindings, which move out of `:app`. OAF's PDF entry point becomes a thin host composable that opens the document in PdfCraft's `AppViewModel` and shows PdfCraft's `AppRoot`.

**Tech Stack:** Kotlin 2.1, Jetpack Compose (BOM 2024.12.01), AGP 8.9.2, UniFFI + JNA (AAR), PdfCraft Rust engine.

**Spec:** the conversation's requirements: PDF UI in Kotlin/Compose only, engine in Rust, OAF's PDF features survive, PdfCraft's own viewer UI, app identity and release pipeline unchanged, `NOTICE`/`ATTRIBUTION` unmodified.

## Global Constraints

- Package `com.prempoddar.oaf`, app id, signing, release pipeline and F-Droid repo unchanged.
- minSdk 29, targetSdk 36, version 1.3.0 (9).
- The engine's `NOTICE` and `ATTRIBUTION` travel unmodified; MIT OR Apache-2.0.
- Commit locally only; never push without being asked.
- No attribution to any tool in code, comments, docs or commit messages.
- The vendored PdfCraft app stays one copy: `rust/apps/pdfcraft-android/android`, patched only where OAF needs a hook, with the patch marked in the file.

## Review Focus

- A PDF opened from another app (content URI) must still save back to where it came from, or offer a copy.
- An encrypted PDF must ask for its password and open with it.
- Back from the viewer must leave OAF's PDF screen, not land on PdfCraft's home screen.
- Changes to a document must not be lost when leaving the screen (save or copy offered).
- The APK must still contain `lib/arm64-v8a/libpdfcraft_android.so` and the licence assets.

---

### Task 1: The `:pdfcraft` module

**Files:**
- Create: `pdfcraft/build.gradle.kts`, `pdfcraft/src/main/AndroidManifest.xml`
- Modify: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts`
- Modify (vendored): `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/PdfcraftApplication.kt`

**Interfaces:**
- Produces: the `:pdfcraft` project, a library with namespace `io.github.artcraftandroid.pdfcraft` holding the vendored app's sources, resources, fonts, Lucide icons, the engine library and the UniFFI bindings.

- [x] **Step 1: Create the module** with the Cargo, UniFFI, font, icon and OCR-model tasks moved from `:app` and from PdfCraft's own build file.
- [x] **Step 2: Compile it**: `./gradlew :pdfcraft:compileDebugKotlin` → BUILD SUCCESSFUL.
- [x] **Step 3: Compile the app**: `./gradlew :app:compileDebugKotlin` → BUILD SUCCESSFUL.

### Task 2: OAF opens PDFs in PdfCraft's viewer

**Files:**
- Modify: `app/src/main/java/com/prempoddar/oaf/OafApp.kt` (extend `PdfcraftApplication`)
- Modify: `app/src/main/java/com/prempoddar/oaf/engine/Engines.kt` (route `FileKind.PDF`)
- Create: `app/src/main/java/com/prempoddar/oaf/ui/viewers/pdf/PdfCraftScreen.kt`
- Create: `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/ui/PdfCraftHost.kt` (OAF's glue: pickers, intents, printing)
- Modify (vendored): `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppRoot.kt` (`onClose` and `empty` parameters)

**Interfaces:**
- Consumes: `AppViewModel.open(uri, password)`, `AppRoot(vm, onBrowse, onPickSignatureImage)`, `PdfcraftTheme`.
- Produces: `PdfScreen(source: DocSource, onBack: () -> Unit)` in OAF's package, replacing the old one.

- [ ] **Step 1: Make `PdfcraftApplication` open** so OAF's `OafApp` can extend it (the engine stays shared per process).
- [ ] **Step 2: Add `onClose` and `empty` to `AppRoot`** (default values keep PdfCraft's own behaviour).
- [ ] **Step 3: Write `PdfCraftHost`** (library): the activity-result launchers and the `AppViewModel` channels the viewer needs (intents, prints, save-copy, file picks, image picks, camera, folder, microphone).
- [ ] **Step 4: Write OAF's `PdfScreen`**: create the `AppViewModel`, open `source.uri`, show `PdfcraftTheme { PdfCraftHost(vm, onClose = { vm.closeDocument(); onBack() }) }`.
- [ ] **Step 5: Route `FileKind.PDF` to it** in `Engines.kt`.
- [ ] **Step 6: Build and install** on the emulator; open a PDF, search, annotate, save, go back.

### Task 3: OAF's extra PDF features in PdfCraft's viewer

**Files:**
- Create: `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/OafExtras.kt` (watermark, flatten form, split into pages, open with)
- Modify (vendored): `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerSheets.kt` (one hook in the More sheet)
- Modify (vendored): the draw tool's files, for rectangle, oval and arrow

**Interfaces:**
- Consumes: `AppViewModel.runTool(doc, name, args)`, `AppViewModel.tell(text)`.
- Produces: the four rows in the More sheet and the three shape tools.

- [ ] **Step 1: Watermark**: `doc_watermark` with the text the reader types.
- [ ] **Step 2: Flatten form**: `doc_flatten` (`fields` true, `comments` false), after a confirmation.
- [ ] **Step 3: Split into pages**: `doc_split` with `every` 1 into a folder, then share the parts.
- [ ] **Step 4: Open with**: hand the document to another app (`ACTION_VIEW` on a shared copy).
- [ ] **Step 5: Rectangle, oval and arrow** in the draw tool (`comment_add` with `rectangle`, `oval` and `arrow`).
- [ ] **Step 6: Test each one on the emulator.**

### Task 4: Remove OAF's old PDF screen

**Files:**
- Delete: `app/src/main/java/com/prempoddar/oaf/ui/viewers/pdf/PdfScreen.kt`, `PdfState.kt`, `PdfRendering.kt`, `PdfPageView.kt`, `PdfPanels.kt`
- Delete: `app/src/main/java/com/prempoddar/oaf/pdf/PdfSession.kt`, `PdfText.kt`, `PdfGeom.kt`, `PdfAnnots.kt`, `PdfContent.kt` and the rest of `PdfTools.kt`, keeping `ImagesToPdf` (the scan flow uses it).

**Interfaces:**
- Consumes: nothing.
- Produces: one PDF viewer in the app.

- [ ] **Step 1: Delete the old screen and its wrappers.**
- [ ] **Step 2: Keep `ImagesToPdf`** in `com.prempoddar.oaf.pdf`.
- [ ] **Step 3: Run the unit tests** and fix what the deletion broke.

### Task 5: Tests, docs and the release build

**Files:**
- Modify: `README.md`, `docs/changelog/index.html` when the version moves.

- [ ] **Step 1: `./gradlew :app:testDebugUnitTest`** → all green.
- [ ] **Step 2: `./gradlew :app:assembleRelease`** → the APK has the engine, the licences and the new viewer.
- [ ] **Step 3: Smoke test** the release APK on the emulator.
- [ ] **Step 4: Commit** each task locally.
