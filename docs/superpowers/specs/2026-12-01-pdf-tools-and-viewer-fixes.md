# PDF tools and viewer fixes: design

## Goal

Make OAF's PDF viewer and file tools behave the way people expect: folders stay current, leaving an
edited PDF asks what to do, pages can be added to an open PDF, protected files can be combined or
unlocked with their password, compression can target a size, and every PDF tool lives in one place
in Tools.

## Decisions

1. **Folder refresh.** Every local folder watches itself with a `FileObserver` and also refreshes
   every 2 seconds while the screen is in front. Created, shared, downloaded, renamed and deleted
   files all appear without leaving the folder. Remote folders (SMB/FTP) are not part of this
   change.
2. **Leaving an edited PDF.** When the document has unsaved changes, leaving by the back arrow or
   system back shows Save / Discard / Cancel. Save does what the check mark does. Discard closes
   without writing. Cancel stays. A clean document closes without a prompt. The prompt is skipped
   while the app is backgrounded so a pause cannot save behind the prompt.
3. **Add pages to an open PDF.** The viewer's More sheet replaces Create PDF with Add pages: Scan,
   Photos, File. Pages go in after the current page. Scan reuses the existing insert-scan flow.
   Photos become a PDF through the engine and are inserted. File accepts a PDF.
4. **Create PDF.** Creating a new document stays in the Tools group, where it belongs. It is no
   longer offered from inside an open document.
5. **Combine and security.** Combine asks for a file's password when it needs one, then retries.
   A file that still cannot be combined is refused with a message naming it. The existing engine
   `doc_combine` passwords argument is used; a new read-only `doc_combine_check` tool reports
   `ok`, `password`, `wrong_password`, `not_permitted` or `unreadable` for one file before the
   combine runs. A user password is never bypassed.
6. **Remove password.** The viewer's More sheet shows Remove password for an encrypted document.
   It writes an unencrypted copy. If the engine needs the permissions password, a dialog asks for
   it and retries.
7. **Compress to a size.** Compress gains Custom with a number and a KB/MB choice. The target must
   be at least 10 KB and smaller than the current file, so no nonsense or useless target is
   accepted. The app tries the preset qualities from best to smallest and stops at the first
   result at or under the target. If none fits, it reports the smallest result and writes nothing.
8. **One PDF tools group.** The home Tools section gets a PDF tools group: Scan to PDF, Pictures
   to PDF, Compress, Set password, Remove password, Combine, Split, Watermark, Flatten. Scan and
   Pictures keep their existing flows. The rest open one tool screen: pick the file, set the
   options, run, then open or share the result. These one-shot tools use `MobileSession` directly,
   as Pictures to PDF already does, so they do not need the viewer or its view model.

## Architecture

- Viewer changes live in the vendored PdfCraft sources under
  `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/` and in
  OAF-owned files under `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/`.
- Browser changes live in `app/src/main/java/com/prempoddar/oaf/ui/browser/`.
- The one-shot PDF tools live in `app/src/main/java/com/prempoddar/oaf/pdf/` and
  `app/src/main/java/com/prempoddar/oaf/ui/pdf/`, using the `MobileSession` binding that
  `ImagesToPdf` already uses.
- One engine addition: `doc_combine_check` in the automation crate, wrapping the existing
  `combine_source_check`.
- Shared compression settings and size parsing live in
  `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/PdfCompression.kt` so the viewer and
  the one-shot tools use the same attempts and the same validation.

## Constraints

- Package `com.prempoddar.oaf`, app id, signing and release pipeline unchanged.
- minSdk 29, targetSdk 36.
- Engine stays in Rust; PDF UI stays in Kotlin/Compose.
- No new dependencies.
- No AI attribution in code, docs or commits. Commit only, never push unless asked.

## Non-goals

- Live refresh for SMB/FTP folders.
- Bypassing a document's open password.
- Editing the source file in place from the one-shot tools; they write a new copy.
- Combining more than 12 files (the existing limit stays).

## Risks

- `FileObserver` can miss events on some FUSE and MediaStore paths. The 2 second refresh covers
  those.
- A custom compression target may be physically unreachable for a text-only PDF. The app refuses
  to write a result above the target and says what the smallest result was.
- A protected file may need a permissions password the user does not have. The app says so and
  does not add the file.
- Trying several compression settings can take time on image-heavy files. The busy message stays
  up for the whole run.
