# Grid tiles fill their cells; remove the Open a file tool

Date: 2026-12-03
Status: approved

## Goal

1. Grid view: every preview fills its square cell, so folders, documents and archives no longer sit as a small tile inside a large grey area. Columns stay adaptive at 112dp, so the tile and the column count follow the screen width.
2. Remove the "Open a file" row from Tools, along with its route and home target. The folder browser, categories and search already open files; the PDF tools keep their own picker.

## Task 1: Fill the grid preview

File: `app/src/main/java/com/prempoddar/oaf/ui/browser/FileItems.kt`

In `FileCell`:

- Give the preview `Box` a background that covers the whole square: `primaryContainer` for folders, `color.copy(alpha = 0.16f)` for other kinds, where `color` is `familyColor(kind, paper.dark)`.
- Replace the `KindMark(e.kind, e.file, 64.dp)` fallback with:
  - APK with a thumbnail: `Image(thumb, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(12.dp))`.
  - Folder: `Icon(Icons.Rounded.Folder, tint = onPrimaryContainer, modifier = Modifier.fillMaxSize(0.42f))`.
  - Other file kinds: `Text(extLabel(kind), style = headlineMedium, color = color)`.
- Keep image/video thumbnails full-bleed with the existing crop and play badge.
- Keep the selection badge and the two-line name below unchanged.

`KindMark` stays as it is for list rows.

## Task 2: Remove the Open a file tool

Files:

- `app/src/main/java/com/prempoddar/oaf/ui/browser/FilesHome.kt`
  - Delete the `SettingsRow("Open a file", ...)` line.
  - Delete the `InsertDriveFile` import.
  - Delete `data object OpenFile : HomeTarget`.
- `app/src/main/java/com/prempoddar/oaf/MainActivity.kt`
  - Delete `HomeTarget.OpenFile -> nav.navigate("openfile")`.
  - Delete the `composable("openfile") { ... }` block.
  - Leave `OafPicker` alone; `PdfToolScreen` still uses it.

## Task 3: Verify

- `./gradlew :app:assembleDebug` succeeds.
- `./gradlew :app:testDebugUnitTest` succeeds.
- `grep` finds no remaining `HomeTarget.OpenFile`, `"openfile"` or `InsertDriveFile` references.
- Visual check on a device or emulator is not possible in this session (no device attached); the build and a code read stand in for it.

## Commits

1. `Fill grid previews instead of small tiles on grey`
2. `Remove the Open a file tool`
