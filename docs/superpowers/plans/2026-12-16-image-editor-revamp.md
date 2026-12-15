# Image Editor Revamp Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Revamp the image editor layout and controls, add date/location/caption metadata editing with copy from another image or video, and add the App website link in About.

**Architecture:** Pure metadata parsing and ExifInterface read/write in `edit/ImageMetadata.kt`; reusable editor chrome in `ui/edit/ImageEditorControls.kt`; metadata task sheet in `ui/edit/MetadataSheet.kt`; editor state, preview and panels in `ui/edit/ImageEditor.kt`; About row in `ui/design/AppearanceScreen.kt`.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, AndroidX ExifInterface 1.3.7, MediaMetadataRetriever, Robolectric and JUnit tests.

**Spec:** docs/superpowers/specs/2026-12-16-image-editor-revamp-design.md

## Global Constraints

- minSdk 29, targetSdk 36, package com.prempoddar.oaf, no new dependencies or permissions.
- Saving writes a new copy; the original is never modified.
- No AI attribution in code, docs or commits. No em or en dashes in prose. Commit only, do not push.
- Metadata writes must support JPEG, PNG and WebP through ExifInterface.saveAttributes().

## Review Focus

- Picking a file with only a date, only a location, or neither must fill only what exists and say what was found.
- Typing one coordinate or an out-of-range coordinate must block saving with a clear inline message, not write partial GPS.
- Cancelling the system metadata file picker must leave current metadata untouched.
- A video with a UTC MP4 date must convert to local time; a video without location must not crash on Android 10.
- Undo then a new edit must clear redo; redo after several undos must restore the right bitmap.

---

### Task 1: Metadata model, parsers and ExifInterface helpers

**Files:**
- Create: `app/src/main/java/com/prempoddar/oaf/edit/ImageMetadata.kt`
- Create: `app/src/test/java/com/prempoddar/oaf/edit/ImageMetadataTest.kt`

**Interfaces:**
- Produces:
  - `data class ImageMetadata(val taken: java.time.LocalDateTime? = null, val latitude: Double? = null, val longitude: Double? = null, val caption: String? = null)` with `val hasLocation: Boolean`.
  - `fun parseExifDate(raw: String?): LocalDateTime?`, `fun formatExifDate(dt: LocalDateTime): String`
  - `fun parseVideoDate(raw: String?, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime?`
  - `fun parseVideoLocation(raw: String?): Pair<Double, Double>?`
  - `fun parseLocationInput(lat: String, lon: String): LocationInput` sealed result (`Empty`, `Valid(lat, lon)`, `Invalid`).
  - `fun formatCoordinate(value: Double, latitude: Boolean): String`
  - `fun readImageMetadata(context: Context, source: DocSource): ImageMetadata`
  - `fun readPickedMetadata(context: Context, uri: Uri): ImageMetadata`
  - `fun applyMetadata(out: File, metadata: ImageMetadata)`
  - `fun copyDetails(context: Context, source: DocSource, out: File)` (moved from ImageEditor.kt)

- [ ] **Step 1: Write failing parser tests** for EXIF date round trip, MP4 UTC date conversion, ISO 6709 location with altitude, comma location, invalid or out-of-range inputs, and `parseLocationInput` Empty/Valid/Invalid cases.
- [ ] **Step 2: Run `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew testDebugUnitTest --tests com.prempoddar.oaf.edit.ImageMetadataTest`** and confirm it fails to compile.
- [ ] **Step 3: Implement `ImageMetadata.kt`** with pure parsers plus ExifInterface read/write and MediaMetadataRetriever video read guarded by `Build.VERSION.SDK_INT >= 30` for `METADATA_KEY_LOCATION`. `applyMetadata` writes date tags and offset, sets or clears GPS tags including altitude/timestamp, and sets or clears `TAG_IMAGE_DESCRIPTION`. `copyDetails` moves the existing tag list and applies to JPEG, PNG and WebP.
- [ ] **Step 4: Run the same test command** and confirm all tests pass.
- [ ] **Step 5: Commit** `Image metadata model and helpers`.

### Task 2: Metadata task sheet and save pipeline

**Files:**
- Create: `app/src/main/java/com/prempoddar/oaf/ui/edit/MetadataSheet.kt`
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/edit/ImageEditor.kt` (metadata state, picker launcher, save sheet and save pipeline)
- Modify: `app/src/main/java/com/prempoddar/oaf/edit/ImageMetadata.kt` only if a helper signature needs a small addition.

**Interfaces:**
- Consumes Task 1 metadata types and helpers.
- Produces `@Composable fun MetadataSheet(metadata, latText, lonText, caption, valid, copying, message, info, onLat, onLon, onCaption, onPickDateTime, onClearDateTime, onClearLocation, onPickFile, onReset, onDismiss)` and `@Composable fun SaveImageSheet(...)`.
- Consumes existing `ToolSheet`, `SheetHeader`, `SheetLabel`, `CardSection`, `SheetActions`, `BigButton`, `PillTextField`, `SegmentedBar`, `ToggleCard`.

- [ ] **Step 1: Build the sheet UI** with date/time row opening Android date then time pickers, latitude/longitude fields with inline validation, caption field, copy-from-file button with progress and result message, read-only file details, reset and Done.
- [ ] **Step 2: Wire editor state** in `ImageEditor`: load original metadata on IO, hold taken/lat/lon/caption and `metadataTouched`, launch `ActivityResultContracts.OpenDocument()` for `image/*` and `video/*`, ignore null results, fill only found fields, keep current metadata on failure, expose `metadataValid`.
- [ ] **Step 3: Replace save dialog** with `SaveImageSheet` and update save pipeline: encode, copy original details when the toggle is on (all formats), write edited metadata when touched, delete the partial output if metadata writing fails.
- [ ] **Step 4: Compile and run metadata tests**; fix issues.
- [ ] **Step 5: Commit** `Metadata editor sheet and save flow`.

### Task 3: Editor shell and controls revamp

**Files:**
- Create: `app/src/main/java/com/prempoddar/oaf/ui/edit/ImageEditorControls.kt`
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/edit/ImageEditor.kt` (shell, tool panels, redo stack, compact controls)
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/design/Components.kt` (optional `size` on `Swatch`).

**Interfaces:**
- Produces `enum class EditorTool(val label: String, val icon: ImageVector)`, `EditorTopBar`, `HoldButton`, `EditorToolRail`, `OptionsDock`, `EditorSlider`, `EditorChoiceRow`, `EditorActionRow`.
- Consumes `SegmentedBar`, `Swatch`, `PillTextField`, `EmptyState`-style spacing, existing icons. Keeps all pixel operations from `ImageOps` and `ImageEffects` unchanged.

- [ ] **Step 1: Write controls file** with top bar (close, undo, redo, hold compare, save), equal 68 dp rail slots, max-height dock with vertical scroll, compact value sliders and horizontal choice chips.
- [ ] **Step 2: Rewrite ImageEditor shell** to use the controls, dark preview canvas with size badge and busy indicator, portrait bottom dock and landscape right dock, per-tool panels with consistent 16 dp margins and aligned action rows.
- [ ] **Step 3: Add redo stack** so new edits clear redo and undo/redo swap bitmaps correctly; keep existing compare and look preview behavior.
- [ ] **Step 4: Build debug APK** with `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew assembleDebug` and confirm success.
- [ ] **Step 5: Commit** `Revamp image editor layout and controls`.

### Task 4: About app website link

**Files:**
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/design/AppearanceScreen.kt`

- [ ] **Step 1: Add an "App website" SettingsRow** under Links using `Icons.Rounded.Language`, summary `prempoddar.is-a.dev/OAF/`, opening `https://prempoddar.is-a.dev/OAF/`.
- [ ] **Step 2: Commit** `Add app website link to About`.

### Task 5: Verification

- [ ] **Step 1: Run `JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew testDebugUnitTest`** and confirm all tests pass.
- [ ] **Step 2: Run `git diff --check` and scan added prose for em or en dashes.**
- [ ] **Step 3: Smoke test on the emulator** if available: editor layout in portrait and landscape, undo/redo, save with edited metadata, copy metadata from a picked file, About link. Shut the emulator down when done.
