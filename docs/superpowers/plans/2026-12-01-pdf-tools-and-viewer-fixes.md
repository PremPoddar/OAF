# PDF Tools and Viewer Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Keep folders current, ask before discarding PDF edits, add pages to an open PDF, make protected files usable with their password, compress to a chosen size, and put every PDF tool in one Tools group.

**Architecture:** The viewer fixes live in the vendored PdfCraft sources under `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/` and in OAF-owned files under `pdfcraft/src/main/`. The browser refresh is in `app/src/main/java/com/prempoddar/oaf/ui/browser/`. The one-shot PDF tools use `MobileSession` directly, as `ImagesToPdf` already does, so they do not need the viewer or its view model. One engine tool is added: `doc_combine_check`.

**Tech Stack:** Kotlin, Jetpack Compose, Navigation Compose, Rust (UniFFI), Gradle, Android SDK 36, minSdk 29.

**Spec:** `docs/superpowers/specs/2026-12-01-pdf-tools-and-viewer-fixes.md`

## Global Constraints

- Package `com.prempoddar.oaf`, app id and signing unchanged.
- minSdk 29, targetSdk 36.
- Engine in Rust, PDF UI in Kotlin/Compose.
- No new dependencies.
- No AI attribution in code, docs or commits.
- Commit locally. Never push unless the user asks.
- Build with `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew ... --offline`.
- Kotlin tests: `:app:testDebugUnitTest`. Rust tests: `cargo test -p pdfcraft-automation` (plus annot and engine for the full run).

## Review Focus

- **Back with unsaved edits and a read-only source:** Save must reach the existing read-only copy prompt, Discard must close without writing, Cancel must stay. Task 2 checks all three on the emulator.
- **Adding pages while on the last page:** the insert position must clamp to the end, not fail. Task 3 checks it.
- **Combining a file that has an open password but no copy restriction:** the password must be accepted and the file added. Task 1 and Task 4 check it.
- **Compress target equal to or larger than the file, or below 10 KB:** the action stays disabled and no file is written. Task 6 tests the validation.
- **Tools group on a file that needs a password or is not a PDF:** the screen asks for the password or says the file cannot be used, without crashing. Task 9 checks it.

---

### Task 1: Engine tool `doc_combine_check`

**Files:**
- Modify: `rust/crates/automation/src/tools.rs:265` (next to `doc_combine`)
- Modify: `rust/crates/automation/src/dispatch.rs:159`
- Modify: `rust/crates/automation/src/assemble.rs:290` (next to `doc_combine`)
- Test: `rust/crates/automation/src/tests.rs`

**Interfaces:**
- Consumes: `pdfcraft_engine::combine_source_check(&Arc<Vec<u8>>, Option<&str>) -> Result<(), SourceProblem>`.
- Produces: tool `doc_combine_check`, args `{ "path": String, "password": String? }`, result `{ "ok": Boolean, "problem": "password" | "wrong_password" | "not_permitted" | "unreadable", "message": String? }`.

- [ ] **Step 1: Write the failing test**

Append to `rust/crates/automation/src/tests.rs`:

```rust
#[test]
fn combine_check_reports_a_password_or_permissions_problem() {
    let mut a = Automation::new();
    let dir = std::env::temp_dir().join(format!("pdfcraft-combine-check-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let plain = dir.join("plain.pdf");
    std::fs::write(&plain, numbered_pages(2)).unwrap();
    let path = plain.to_string_lossy().to_string();

    let ok = json(&mut a, "doc_combine_check", json!({ "path": path }));
    assert_eq!(ok["ok"], true);

    let id = json(&mut a, "doc_open", json!({ "path": path }))["doc"].as_u64().unwrap();
    json(&mut a, "doc_protect", json!({
        "doc": id, "open_password": "pw", "permissions_password": "owner"
    }));
    let locked = dir.join("locked.pdf");
    json(&mut a, "doc_save", json!({ "doc": id, "path": locked.to_string_lossy(), "full": true }));
    json(&mut a, "doc_close", json!({ "doc": id, "discard_changes": true }));

    let need = json(&mut a, "doc_combine_check", json!({ "path": locked.to_string_lossy() }));
    assert_eq!(need["problem"], "password");
    let wrong = json(&mut a, "doc_combine_check", json!({ "path": locked.to_string_lossy(), "password": "nope" }));
    assert_eq!(wrong["problem"], "wrong_password");
    let denied = json(&mut a, "doc_combine_check", json!({ "path": locked.to_string_lossy(), "password": "pw" }));
    assert_eq!(denied["problem"], "not_permitted");
    let owner = json(&mut a, "doc_combine_check", json!({ "path": locked.to_string_lossy(), "password": "owner" }));
    assert_eq!(owner["ok"], true);
}
```

- [ ] **Step 2: Run the test and see it fail**

Run: `cargo test -p pdfcraft-automation combine_check_reports`
Expected: FAIL with "unknown tool doc_combine_check".

- [ ] **Step 3: Implement the tool**

In `tools.rs`, after the `doc_combine` entry, add:

```rust
t("doc_combine_check", "Check a file for Combine", "Report whether a file can be combined and why not: ok, or problem password, wrong_password, not_permitted or unreadable. Read only.")
    .ro()
    .with(schema(json!({
        "path": { "type": "string" },
        "password": { "type": "string", "description": "Open or permissions password for an encrypted file." }
    }), &["path"])),
```

In `assemble.rs`, next to `doc_combine`, add:

```rust
pub(crate) fn doc_combine_check(&mut self, a: &Args) -> Result<Value> {
    let path = self.resolve(a.str("path")?, false)?;
    let password = a.opt_str("password")?;
    let bytes = Arc::new(read_input_bytes(&path).map_err(|e| failed(format!("{}: {e}", path.display())))?);
    let out = match pdfcraft_engine::combine_source_check(&bytes, password.as_deref()) {
        Ok(()) => json!({ "ok": true }),
        Err(pdfcraft_engine::SourceProblem::Password) => json!({ "ok": false, "problem": "password" }),
        Err(pdfcraft_engine::SourceProblem::WrongPassword) => json!({ "ok": false, "problem": "wrong_password" }),
        Err(pdfcraft_engine::SourceProblem::NotPermitted) => json!({ "ok": false, "problem": "not_permitted" }),
        Err(pdfcraft_engine::SourceProblem::Unreadable(m)) => json!({ "ok": false, "problem": "unreadable", "message": m }),
    };
    Ok(out)
}
```

Use `self.resolve` and `read_input_bytes` (already imported in `assemble.rs`) so the automation's read roots apply, as `doc_combine` does. `SourceProblem` is re-exported by `pdfcraft_engine`; use its full path as above.

In `dispatch.rs`, after `"doc_combine" => self.doc_combine(&a)?,`, add:

```rust
"doc_combine_check" => self.doc_combine_check(&a)?,
```

- [ ] **Step 4: Run the test and the crate**

Run: `cargo test -p pdfcraft-automation`
Expected: PASS, including the new test.

- [ ] **Step 5: Commit**

```bash
git add rust/crates/automation/src/tools.rs rust/crates/automation/src/dispatch.rs rust/crates/automation/src/assemble.rs rust/crates/automation/src/tests.rs
git commit -m "PDF: check a file before combining it"
```

---

### Task 2: Save / Discard / Cancel when leaving an edited PDF

**Files:**
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt:272` (`closeDocument`), `:328` (`saveAndClose`), `:360` (`onPause`)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppRoot.kt:81` (default `onClose`) and near `:153` (dialogs)
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/viewers/pdf/PdfCraftScreen.kt:33`
- Modify: `pdfcraft/src/main/res/values/strings.xml`
- Test: emulator (`oaf-test`)

**Interfaces:**
- Produces: `AppViewModel.requestClose(then: () -> Unit)`, `AppViewModel.answerClose(save: Boolean?)`.
- `closeDocument(then: () -> Unit)` keeps its current behavior for programmatic closes.

- [ ] **Step 1: Add the strings**

In `pdfcraft/src/main/res/values/strings.xml`:

```xml
<string name="root_close_title">Save changes?</string>
<string name="root_close_body">Save your changes to %1$s before closing?</string>
```

Use the existing `common_save`, `root_discard` and `common_cancel` strings.

- [ ] **Step 2: Add the close prompt state and methods**

In `AppViewModel.kt`:

```kotlin
data class ClosePrompt(val doc: OpenDocument, val then: () -> Unit)
var closePrompt by mutableStateOf<ClosePrompt?>(null)
    private set

/** Back from the viewer: ask before dropping unsaved changes, then close. */
fun requestClose(then: () -> Unit) {
    val doc = document ?: run { then(); return }
    if (doc.controller.tool != ViewerTool.None) leaveTool(doc)
    if (doc.info.dirty) {
        closePrompt = ClosePrompt(doc, then)
        return
    }
    closeDocument(then)
}

/** The close prompt's answer: true saves, false discards, null stays. */
fun answerClose(save: Boolean?) {
    val prompt = closePrompt ?: return
    closePrompt = null
    when (save) {
        true -> closeDocument(prompt.then)
        false -> discardAndClose(prompt.doc, prompt.then)
        null -> Unit
    }
}
```

Add `discardAndClose`:

```kotlin
private fun discardAndClose(doc: OpenDocument, then: () -> Unit) {
    val eng = engine ?: run { then(); return }
    viewModelScope.launch {
        then()
        document = null
        saveAndClose(eng, doc, keepChanges = false)
        readingMode = false
        refreshRecents()
        if (doc.fromOtherApp) leave.trySend(Unit)
    }
}
```

Change `saveAndClose` to take `keepChanges: Boolean = true` and wrap only the `save(doc)` call:

```kotlin
private suspend fun saveAndClose(eng: Engine, doc: OpenDocument, keepChanges: Boolean = true) {
    // ... existing recents bookkeeping stays ...
    if (keepChanges) save(doc)
    // ... existing size refresh and closeQuietly stay ...
}
```

In `onPause`, do not save while the prompt is up:

```kotlin
fun onPause() {
    if (closePrompt != null) return
    // ... existing body ...
}
```

- [ ] **Step 3: Show the dialog**

In `AppRoot.kt`, next to the `readOnlyPrompt` dialog. `PdfDialog` gained an optional `neutral` action (a third pill, stacked when present) for Save / Discard / Cancel:

```kotlin
vm.closePrompt?.let { p ->
    PdfDialog(
        onDismiss = { vm.answerClose(null) },
        title = stringResource(R.string.root_close_title),
        confirm = stringResource(R.string.common_save),
        onConfirm = { vm.answerClose(true) },
        neutral = stringResource(R.string.root_discard),
        onNeutral = { vm.answerClose(false) },
        dismiss = stringResource(R.string.common_cancel),
        onDismissButton = { vm.answerClose(null) },
    ) {
        Text(stringResource(R.string.root_close_body, p.doc.name), color = c.text, fontSize = 14.sp)
    }
}
```

In `Components.kt`, `PdfDialog` takes `neutral: String? = null` and `onNeutral: () -> Unit = {}`; when `neutral` is set the actions stack in a column (three pills don't fit one row at the dialog's width).

Change the default `onClose` in `AppRoot` from `{ vm.closeDocument() }` to `{ vm.requestClose {} }`.

- [ ] **Step 4: Route OAF's back through the prompt**

In `PdfCraftScreen.kt`:

```kotlin
PdfCraftHost(vm, onClose = {
    vm.requestClose { onBack() }
})
```

- [ ] **Step 5: Build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Check on the emulator**

1. Open a PDF, draw a stroke, press the top-bar back arrow. The dialog appears.
2. Cancel returns to the viewer with the stroke still there.
3. Back, then Discard: the viewer closes and reopening the file shows no stroke.
4. Draw again, back, then Save: reopening shows the stroke.
5. Open a read-only PDF from a content provider, draw, back, Save: the existing Save a copy / Discard prompt follows.

- [ ] **Step 7: Commit**

```bash
git add rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppRoot.kt app/src/main/java/com/prempoddar/oaf/ui/viewers/pdf/PdfCraftScreen.kt pdfcraft/src/main/res/values/strings.xml
git commit -m "PDF: ask before leaving unsaved edits"
```

---

### Task 3: Add pages to an open PDF

**Files:**
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerController.kt:45` (enum)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerScreen.kt:447` (sheet host)
- Create: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/AddPagesSheet.kt`
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerSheets.kt:134` (replace Create PDF row)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt` (photo picks)
- Modify: `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/ui/PdfCraftHost.kt` (photo picker)
- Modify: `pdfcraft/src/main/res/values/strings.xml`
- Test: emulator

**Interfaces:**
- Produces: `AppViewModel.pickPhotosForPages(doc: OpenDocument, at: Int)`, `AppViewModel.onPagePhotosPicked(uris: List<Uri>)`, `AppViewModel.pagePhotoPicks: Channel<Unit>`.
- Insert position is `min(doc.viewer.currentPage + 2, doc.info.pages.size + 1)` (1-based, after the current page).

- [ ] **Step 1: Add the sheet and strings**

Add to `ViewerSheet`: `AddPages`.

Add strings to `pdfcraft/src/main/res/values/strings.xml`:

```xml
<string name="sheet_add_pages">Add pages</string>
<string name="add_pages_scan">Scan pages</string>
<string name="add_pages_photos">From photos</string>
<string name="add_pages_file">From a PDF file</string>
```

Create `AddPagesSheet.kt`:

```kotlin
@Composable
fun AddPagesSheet(vm: AppViewModel, doc: OpenDocument) {
    val ctl = doc.controller
    val at = minOf(doc.viewer.currentPage + 2, doc.info.pages.size + 1)
    PdfSheet(onDismiss = { ctl.sheet = ViewerSheet.None }, topReserve = TopBarHeight) {
        SheetRow(LucideIcons.FileScan, stringResource(R.string.add_pages_scan)) {
            ctl.sheet = ViewerSheet.None
            vm.insertScanAt = doc to at
            vm.startScan()
        }
        SheetRow(LucideIcons.Image, stringResource(R.string.add_pages_photos)) {
            ctl.sheet = ViewerSheet.None
            vm.pickPhotosForPages(doc, at)
        }
        SheetRow(LucideIcons.FilePlus2, stringResource(R.string.add_pages_file)) {
            ctl.sheet = ViewerSheet.None
            vm.pickInsertFile(doc, at)
        }
    }
}
```

Use `LucideIcons.FileScan`, `LucideIcons.Image` and `LucideIcons.FilePlus2`; all three exist in `rust/assets/icons`.

- [ ] **Step 2: Wire the sheet**

In `ViewerScreen.kt`:

```kotlin
ViewerSheet.AddPages -> AddPagesSheet(vm, doc)
```

In `ViewerSheets.kt`, replace the Create PDF row with:

```kotlin
SheetRow(LucideIcons.FilePlus2, stringResource(R.string.sheet_add_pages), { close(); ctl.sheet = ViewerSheet.AddPages }, chevron = true)
```

- [ ] **Step 3: Add the photo insert flow**

In `AppViewModel.kt`:

```kotlin
val pagePhotoPicks = Channel<Unit>(Channel.BUFFERED)
private var insertPhotosAt: Pair<OpenDocument, Int>? = null

fun pickPhotosForPages(doc: OpenDocument, at: Int) {
    insertPhotosAt = doc to at
    pagePhotoPicks.trySend(Unit)
}

fun onPagePhotosPicked(uris: List<Uri>) {
    val (doc, at) = insertPhotosAt ?: return
    insertPhotosAt = null
    if (uris.isEmpty()) return
    job(text(R.string.msg_busy_adding_pages)) { eng ->
        val files = withContext(Dispatchers.IO) { uris.map { copyIn(it) } }
        val out = tempFile("pdf")
        val created = eng.tool("doc_create", mapOf(
            "from" to "images", "paths" to files.map { it.absolutePath }, "dpi" to 150,
        )).optLong("doc")
        try {
            eng.tool("doc_save", mapOf("doc" to created, "path" to out.absolutePath, "full" to true))
        } finally {
            runCatching { eng.tool("doc_close", mapOf("doc" to created, "discard_changes" to true)) }
        }
        eng.tool("page_insert_file", mapOf("doc" to doc.id, "path" to out.absolutePath, "at" to at))
        refresh(doc)
    }
}
```

Add `msg_busy_adding_pages` to the strings. `job` and `refresh` already exist; match their signatures.

- [ ] **Step 4: Ask the host for the photos**

In `PdfCraftHost.kt`, add:

```kotlin
val pickPagePhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> vm.onPagePhotosPicked(uris) }
```

and in the `LaunchedEffect`:

```kotlin
launch { for (u in vm.pagePhotoPicks) pickPagePhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
```

- [ ] **Step 5: Build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Check on the emulator**

1. Open the 3-page test PDF on page 1. More, Add pages, From photos. Pick one image. It becomes page 2.
2. Open the file, go to the last page, Add pages, From a PDF file. Pick a 2-page PDF. It appends at the end.
3. Add pages, Scan pages. The scanner opens and the result is inserted after the current page.

- [ ] **Step 7: Commit**

```bash
git add rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/AddPagesSheet.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerController.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerScreen.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerSheets.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/ui/PdfCraftHost.kt pdfcraft/src/main/res/values/strings.xml
git commit -m "PDF: add pages to the open document"
```

---

### Task 4: Combine with passwords

**Files:**
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/ToolScreens.kt:416` (`CombineScreen`), `:504` (`PickedFile`)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt:2202` (`combine`)
- Modify: `pdfcraft/src/main/res/values/strings.xml`
- Test: emulator

**Interfaces:**
- Consumes: `doc_combine_check` from Task 1.
- Produces: `PickedFile.password: String?`, `PickedFile.owner: Boolean`, `AppViewModel.combinePasswordFor: CombinePassword?`, `AppViewModel.answerCombinePassword(password: String?)`.

- [ ] **Step 1: Add the password field**

In `ToolScreens.kt`:

```kotlin
data class PickedFile(val uri: android.net.Uri, val name: String, val size: Long?, val password: String? = null, val owner: Boolean = false)
```

`owner` records that `password` is the permissions password, so a second `not_permitted` is final instead of asking again.

- [ ] **Step 2: Check before combining**

In `AppViewModel.kt`:

```kotlin
/** A file Combine needs a password for: its index, whether the last try was wrong, and whether
 *  the password asked for is the permissions one. */
data class CombinePassword(val index: Int, val wrong: Boolean = false, val owner: Boolean = false)

var combinePasswordFor by mutableStateOf<CombinePassword?>(null)
    private set
private var combineName: String? = null

fun combine(name: String) {
    val files = combineFiles
    if (files.size !in 2..12) return
    combineName = name
    viewModelScope.launch {
        val eng = engine ?: return@launch
        val copies = withContext(Dispatchers.IO) { files.map { copyIn(it.uri) } }
        for ((index, copy) in copies.withIndex()) {
            val file = files[index]
            val checked = withContext(Dispatchers.IO) {
                runCatching {
                    eng.tool("doc_combine_check", mapOf("path" to copy.absolutePath, "password" to file.password))
                }.getOrNull()
            } ?: continue
            when (checked.optString("problem")) {
                "password" -> { combinePasswordFor = CombinePassword(index); return@launch }
                "wrong_password" -> { combinePasswordFor = CombinePassword(index, wrong = true, owner = file.owner); return@launch }
                "not_permitted" -> {
                    // an open password doesn't lift the copying restriction; the permissions one does
                    if (!file.owner) combinePasswordFor = CombinePassword(index, owner = true)
                    else tell(text(R.string.msg_combine_not_allowed, file.name))
                    return@launch
                }
                "unreadable" -> {
                    tell(text(R.string.msg_combine_unreadable, file.name))
                    return@launch
                }
            }
        }
        runCombine(name, files.toList(), copies)
    }
}

private fun runCombine(name: String, files: List<PickedFile>, copies: List<File>) = job(text(R.string.msg_busy_combining)) { eng ->
    val out = tempFile("pdf")
    eng.tool("doc_combine", mapOf(
        "paths" to copies.map { it.absolutePath },
        "passwords" to files.map { it.password },
        "out" to out.absolutePath,
    ))
    toolScreen = null
    combineFiles.clear()
    combinePasswordFor = null
    deliver(out, DocumentFiles.safeName(name))
}

fun answerCombinePassword(password: String?) {
    val ask = combinePasswordFor ?: return
    combinePasswordFor = null
    val file = combineFiles.getOrNull(ask.index) ?: return
    if (password == null) {
        tell(text(R.string.msg_combine_not_allowed, file.name))
        return
    }
    combineFiles[ask.index] = file.copy(password = password, owner = ask.owner)
    combineName?.let { combine(it) }
}
```

`eng.tool` returns a `JSONObject`, so use its `optString` directly. Do not copy the file again in `runCombine`; the copies made for the check are the ones combined.

- [ ] **Step 3: Show the password dialog**

In `CombineScreen`, after the existing dialogs:

```kotlin
vm.combinePasswordFor?.let { ask ->
    var pw by remember(ask) { mutableStateOf("") }
    PdfDialog(
        onDismiss = { vm.answerCombinePassword(null) },
        title = stringResource(if (ask.owner) R.string.combine_owner_title else R.string.combine_password_title),
        confirm = stringResource(R.string.common_open),
        onConfirm = { vm.answerCombinePassword(pw) },
    ) {
        Text(stringResource(if (ask.owner) R.string.combine_owner_body else R.string.combine_password_body, files.getOrNull(ask.index)?.name.orEmpty()), color = c.text, fontSize = 14.sp)
        PdfField(pw, { pw = it }, stringResource(R.string.combine_password_hint), password = true, error = ask.wrong)
        if (ask.wrong) Text(stringResource(R.string.combine_password_wrong), color = c.red, fontSize = 13.sp)
    }
}
```

The owner strings say that the file forbids combining and ask for its permissions (owner) password. Cancelling either dialog says that file could not be added. Add the strings.

- [ ] **Step 4: Build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Check on the emulator**

1. Combine a normal PDF with an encrypted PDF. The password dialog names the encrypted file.
2. A wrong password shows the error. The right password combines both.
3. A PDF that opens without a password but forbids copying asks for its permissions password. With it, the file combines. Without it, Combine says that file cannot be added and stops.

- [ ] **Step 6: Commit**

```bash
git add rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/ToolScreens.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt pdfcraft/src/main/res/values/strings.xml
git commit -m "PDF: combine protected files with their password"
```

---

### Task 5: Remove a password

**Files:**
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt` (near `protect`, `:2215`)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerSheets.kt:134` (next to Set password)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppRoot.kt` (password dialog)
- Modify: `pdfcraft/src/main/res/values/strings.xml`
- Test: emulator

**Interfaces:**
- Produces: `AppViewModel.unprotect(doc: OpenDocument)`, `AppViewModel.unlockPasswordDoc: OpenDocument?`, `AppViewModel.answerUnlockPassword(password: String?)`.

- [ ] **Step 1: Add the action**

In `AppViewModel.kt`:

```kotlin
var unlockPasswordDoc by mutableStateOf<OpenDocument?>(null)
    private set
var unlockPasswordWrong by mutableStateOf(false)
    private set

fun unprotect(doc: OpenDocument, password: String? = doc.password, fromPrompt: Boolean = false) = job(text(R.string.msg_busy_removing_password)) { eng ->
    save(doc)
    val out = tempFile("pdf")
    // Open a second copy: removing security from the open document would leave it unprotected
    // when the reader saves again. `open` (unlike the doc_open tool) reports password failures.
    val copy = eng.command { open(doc.file.absolutePath, password) }.id
    var needsPermissions = false
    try {
        eng.tool("doc_unprotect", mapOf("doc" to copy.toLong()))
        eng.tool("doc_save", mapOf("doc" to copy.toLong(), "path" to out.absolutePath, "full" to true))
    } catch (e: Exception) {
        // "the document's security settings don't allow changing security; open it with the owner password..."
        if (e.userMessage.contains("owner password", ignoreCase = true)) {
            needsPermissions = true
            unlockPasswordWrong = fromPrompt
        } else {
            throw e
        }
    } finally {
        runCatching { eng.command { close(copy, true) } }
    }
    if (needsPermissions) {
        unlockPasswordDoc = doc
        return@job
    }
    unlockPasswordDoc = null
    deliver(out, "${doc.title}_unlocked.pdf")
}

fun answerUnlockPassword(password: String?) {
    val doc = unlockPasswordDoc ?: return
    unlockPasswordDoc = null
    unlockPasswordWrong = false
    if (password != null) unprotect(doc, password, fromPrompt = true)
}
```

The first try uses the password the document was opened with. When that is the open (user) password, the engine refuses and the prompt asks for the permissions (owner) password.

- [ ] **Step 2: Add the row**

In `ViewerSheets.kt`, after the Set password row:

```kotlin
if (doc.info.encrypted) {
    SheetRow(LucideIcons.LockOpen, stringResource(R.string.common_tool_remove_password), { close(); vm.unprotect(doc) })
}
```

Add `common_tool_remove_password` to `pdfcraft/src/main/res/values/strings.xml` (the vendored strings do not have it). Use `LucideIcons.LockOpen`, which exists in `rust/assets/icons`.

- [ ] **Step 3: Ask for the permissions password**

In `AppRoot.kt`, next to the close prompt:

```kotlin
vm.unlockPasswordDoc?.let { d ->
    var pw by remember(d) { mutableStateOf("") }
    PdfDialog(
        onDismiss = { vm.answerUnlockPassword(null) },
        title = stringResource(R.string.unlock_password_title),
        confirm = stringResource(R.string.common_ok),
        onConfirm = { vm.answerUnlockPassword(pw) },
    ) {
        Text(stringResource(R.string.unlock_password_body, d.name), color = c.text, fontSize = 14.sp)
        PdfField(pw, { pw = it }, stringResource(R.string.unlock_password_hint), password = true, error = vm.unlockPasswordWrong)
        if (vm.unlockPasswordWrong) Text(stringResource(R.string.unlock_password_wrong), color = c.red, fontSize = 13.sp)
    }
}
```

Add the strings.

- [ ] **Step 4: Build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Check on the emulator**

1. Open an encrypted PDF with its open password. More, Remove password. A copy `*_unlocked.pdf` is saved and opens without a password.
2. Open a PDF that has only a permissions password. Remove password asks for it, then saves an unencrypted copy.
3. Open a PDF with no password. The row is not shown.

- [ ] **Step 6: Commit**

```bash
git add rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/viewer/ViewerSheets.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppRoot.kt pdfcraft/src/main/res/values/strings.xml
git commit -m "PDF: remove a document password"
```

---

### Task 6: Compress to a chosen size

**Files:**
- Create: `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/PdfCompression.kt`
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/ToolScreens.kt:251` (`CompressScreen`)
- Modify: `rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt:2179` (`compress`)
- Create: `app/src/test/java/com/prempoddar/oaf/pdf/PdfCompressionTest.kt`
- Modify: `pdfcraft/src/main/res/values/strings.xml`

**Interfaces:**
- Produces:
  - `PdfCompression.MIN_TARGET_BYTES: Long = 10L * 1024`
  - `PdfCompression.Settings(ppi: Int, abovePpi: Int, quality: Int)`
  - `PdfCompression.preset(level: Int): Settings`
  - `PdfCompression.attempts(): List<Settings>`
  - `PdfCompression.parseSize(text: String, kb: Boolean): Long?`
  - `PdfCompression.validTarget(bytes: Long?, current: Long): Boolean`
  - `AppViewModel.compressTo(doc: OpenDocument, targetBytes: Long)`

- [ ] **Step 1: Write the failing tests**

Create `app/src/test/java/com/prempoddar/oaf/pdf/PdfCompressionTest.kt`:

```kotlin
package com.prempoddar.oaf.pdf

import io.github.artcraftandroid.pdfcraft.PdfCompression
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCompressionTest {
    @Test fun parses_kb_and_mb() {
        assertEquals(512_000L, PdfCompression.parseSize("500", kb = true))
        assertEquals(1_572_864L, PdfCompression.parseSize("1.5", kb = false))
    }

    @Test fun rejects_nonsense_and_out_of_range() {
        assertNull(PdfCompression.parseSize("", kb = true))
        assertNull(PdfCompression.parseSize("abc", kb = true))
        assertNull(PdfCompression.parseSize("0", kb = true))
        assertNull(PdfCompression.parseSize("-5", kb = true))
        assertFalse(PdfCompression.validTarget(9L * 1024, 20L * 1024))
        assertTrue(PdfCompression.validTarget(10L * 1024, 20L * 1024))
        assertFalse(PdfCompression.validTarget(20L * 1024, 20L * 1024))
        assertFalse(PdfCompression.validTarget(21L * 1024, 20L * 1024))
    }

    @Test fun attempts_run_from_best_to_smallest() {
        val attempts = PdfCompression.attempts()
        assertEquals(5, attempts.size)
        assertEquals(80, attempts.first().quality)
        assertEquals(20, attempts.last().quality)
        assertTrue(attempts.zipWithNext().all { (a, b) -> a.quality >= b.quality })
    }
}
```

- [ ] **Step 2: Run the tests and see them fail**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.prempoddar.oaf.pdf.PdfCompressionTest --offline`
Expected: FAIL, `PdfCompression` unresolved.

- [ ] **Step 3: Implement `PdfCompression`**

Create `pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/PdfCompression.kt`:

```kotlin
package io.github.artcraftandroid.pdfcraft

object PdfCompression {
    const val MIN_TARGET_BYTES = 10L * 1024

    data class Settings(val ppi: Int, val abovePpi: Int, val quality: Int)

    fun preset(level: Int): Settings = when (level) {
        0 -> Settings(72, 108, 40)
        2 -> Settings(300, 450, 80)
        else -> Settings(150, 225, 60)
    }

    fun attempts(): List<Settings> = listOf(
        Settings(300, 450, 80),
        Settings(150, 225, 60),
        Settings(72, 108, 40),
        Settings(72, 108, 30),
        Settings(50, 75, 20),
    )

    fun parseSize(text: String, kb: Boolean): Long? {
        val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0) return null
        val unit = if (kb) 1024.0 else 1024.0 * 1024.0
        return (value * unit).toLong().takeIf { it > 0 }
    }

    fun validTarget(bytes: Long?, current: Long): Boolean =
        bytes != null && bytes >= MIN_TARGET_BYTES && bytes < current
}
```

- [ ] **Step 4: Run the tests and see them pass**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.prempoddar.oaf.pdf.PdfCompressionTest --offline`
Expected: PASS.

- [ ] **Step 5: Add Custom to Compress**

In `CompressScreen`:

```kotlin
var custom by remember { mutableStateOf(false) }
var sizeText by remember { mutableStateOf("") }
var inMb by remember { mutableStateOf(true) }
val current = doc.info.fileSize.toLong()
val target = PdfCompression.parseSize(sizeText, kb = !inMb)
val targetOk = PdfCompression.validTarget(target, current)
val enabled = if (custom) targetOk else true
```

Add a fourth `ToolChoice(custom, stringResource(R.string.tools_compress_custom), stringResource(R.string.tools_compress_custom_desc)) { custom = true }` and set `custom = false` in the three preset choices. When `custom`, show a `PdfField` for the number, a KB/MB switch, the current size, and the allowed range. The action calls:

```kotlin
if (custom) vm.compressTo(doc, target!!) else vm.compress(doc, level)
```

Add strings for the custom label, description, unit, range and the "can't reach" message.

- [ ] **Step 6: Implement `compressTo`**

In `AppViewModel.kt`, make `compress` use `PdfCompression.preset(level)` and add:

```kotlin
fun compress(doc: OpenDocument, level: Int) = job(text(R.string.msg_busy_compressing)) { eng ->
    val s = PdfCompression.preset(level)
    val images = mapOf("downsample" to true, "ppi" to s.ppi, "above_ppi" to s.abovePpi, "compression" to "jpeg", "quality" to s.quality)
    // ... the existing body, with the no-gain check unchanged ...
}

fun compressTo(doc: OpenDocument, target: Long) = job(text(R.string.msg_busy_compressing)) { eng ->
    var smallest = Long.MAX_VALUE
    for (settings in PdfCompression.attempts()) {
        val out = tempFile("pdf")
        val images = mapOf(
            "downsample" to true, "ppi" to settings.ppi, "above_ppi" to settings.abovePpi,
            "compression" to "jpeg", "quality" to settings.quality,
        )
        eng.tool("doc_optimize", mapOf(
            "doc" to doc.id, "path" to out.absolutePath, "color" to images, "gray" to images,
            "discard_thumbnails" to true, "remove_unreferenced_dests" to true,
        ))
        val size = out.length()
        if (size < smallest) smallest = size
        if (size <= target) {
            toolScreen = null
            deliver(out, "${doc.title}_compressed.pdf")
            return@job
        }
        out.delete()
    }
    tell(text(R.string.msg_compress_target_unreachable, android.text.format.Formatter.formatShortFileSize(getApplication(), smallest)))
}
```

`AppViewModel` needs `import io.github.artcraftandroid.pdfcraft.PdfCompression`; `CompressScreen` needs the same import. If `doc_optimize` writes no file for a setting, skip it. Do not deliver a file larger than the target.

- [ ] **Step 7: Build and run the tests**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:testDebugUnitTest :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 8: Check on the emulator**

1. Compress a large image PDF to 500 KB. The saved copy is at or under 500 KB.
2. Type 0, a negative number, 5 KB, or the current size. The action stays disabled and the range is shown.
3. Ask for 10 KB on an image-heavy PDF. The app says it cannot reach that size and writes nothing.

- [ ] **Step 9: Commit**

```bash
git add pdfcraft/src/main/java/io/github/artcraftandroid/pdfcraft/PdfCompression.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/ToolScreens.kt rust/apps/pdfcraft-android/android/app/src/main/java/io/github/artcraftandroid/pdfcraft/ui/AppViewModel.kt app/src/test/java/com/prempoddar/oaf/pdf/PdfCompressionTest.kt pdfcraft/src/main/res/values/strings.xml
git commit -m "PDF: compress to a chosen size"
```

---

### Task 7: Keep an open folder current

**Files:**
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/browser/FolderScreen.kt:127-170`
- Test: emulator

**Interfaces:**
- No new public API. `tick` stays the refresh key.

- [ ] **Step 1: Watch the folder and refresh while visible**

In `FolderScreen`, after `var tick by remember { mutableStateOf(0) }`:

```kotlin
val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
val fsEvents = remember(dir.path) { kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED) }
DisposableEffect(dir.path) {
    val observer = object : android.os.FileObserver(dir, android.os.FileObserver.ALL_EVENTS) {
        override fun onEvent(event: Int, name: String?) { fsEvents.trySend(Unit) }
    }
    observer.startWatching()
    onDispose { observer.stopWatching() }
}
LaunchedEffect(dir.path) {
    // A copy or a delete fires many events; one refresh after the burst is enough.
    for (event in fsEvents) {
        delay(200)
        tick++
    }
}
LaunchedEffect(dir.path, lifecycle) {
    lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
        tick++
        while (true) {
            delay(2000)
            tick++
        }
    }
}
```

Add the imports for `DisposableEffect`, `LocalLifecycleOwner`, `Lifecycle`, `repeatOnLifecycle`, `Channel` and `FileObserver`. `LaunchedEffect`, `delay` and `remember` are already imported.

The observer callback runs on a background thread; `trySend` hands the refresh to the main-thread collector, so no Compose state is written off the main thread.

- [ ] **Step 2: Build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Check on the emulator**

1. Open Downloads and stay there. From a shell, create a file in `/sdcard/Download/`. It appears within 2 seconds.
2. Delete it from the shell. It disappears within 2 seconds.
3. Rename a file from the shell. The new name appears.
4. Background OAF, create a file, return. The file is there.
5. Open a folder with many files. Scrolling and tapping still work; no flicker.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/prempoddar/oaf/ui/browser/FolderScreen.kt
git commit -m "Files: keep the open folder current"
```

---

### Task 8: One-shot PDF tool runner

**Files:**
- Create: `app/src/main/java/com/prempoddar/oaf/pdf/PdfToolRunner.kt`
- Create: `app/src/main/java/com/prempoddar/oaf/pdf/PdfJson.kt`
- Modify: `app/src/main/java/com/prempoddar/oaf/pdf/ImagesToPdf.kt` (use the shared JSON helper)
- Create: `app/src/test/java/com/prempoddar/oaf/pdf/PdfToolRunnerTest.kt`

**Interfaces:**
- Produces:
  - `enum class PdfTool { Compress, Protect, Unprotect, Combine, Split, Watermark, Flatten }`
  - `data class PdfToolOptions(val level: Int = 1, val targetBytes: Long? = null, val password: String? = null, val ownerPassword: String? = null, val passwords: List<String?> = emptyList(), val newPassword: String? = null, val watermark: String? = null)`
  - `sealed interface PdfToolResult { data class Saved(val files: List<File>) : PdfToolResult; data class PasswordNeeded(val index: Int, val wrong: Boolean, val owner: Boolean = false) : PdfToolResult; data class Failed(val message: String) : PdfToolResult }`
  - `object PdfToolRunner { suspend fun run(context: Context, tool: PdfTool, uris: List<Uri>, options: PdfToolOptions): PdfToolResult; fun outputDir(context: Context): File; fun outputName(tool: PdfTool, source: String): String; fun validate(tool: PdfTool, options: PdfToolOptions, sourceBytes: Long): String? }`

`ownerPassword` is the permissions password of an encrypted file; it is used when removing a password. `PasswordNeeded.owner` tells the screen which field the answer belongs in.

- [ ] **Step 1: Write the failing tests**

Create `app/src/test/java/com/prempoddar/oaf/pdf/PdfToolRunnerTest.kt`:

```kotlin
package com.prempoddar.oaf.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PdfToolRunnerTest {
    @Test fun output_names_follow_the_tool() {
        assertEquals("report_compressed.pdf", PdfToolRunner.outputName(PdfTool.Compress, "report.pdf"))
        assertEquals("report_unlocked.pdf", PdfToolRunner.outputName(PdfTool.Unprotect, "report.pdf"))
        assertEquals("report_protected.pdf", PdfToolRunner.outputName(PdfTool.Protect, "report.pdf"))
        assertEquals("report_watermarked.pdf", PdfToolRunner.outputName(PdfTool.Watermark, "report.pdf"))
        assertEquals("report_flattened.pdf", PdfToolRunner.outputName(PdfTool.Flatten, "report.pdf"))
    }

    @Test fun validate_rejects_bad_passwords_and_sizes() {
        assertNotNull(PdfToolRunner.validate(PdfTool.Protect, PdfToolOptions(newPassword = "short"), 100_000))
        assertNull(PdfToolRunner.validate(PdfTool.Protect, PdfToolOptions(newPassword = "longenough"), 100_000))
        assertNotNull(PdfToolRunner.validate(PdfTool.Compress, PdfToolOptions(targetBytes = 9_000), 100_000))
        assertNull(PdfToolRunner.validate(PdfTool.Compress, PdfToolOptions(targetBytes = 50_000), 100_000))
        assertNotNull(PdfToolRunner.validate(PdfTool.Watermark, PdfToolOptions(watermark = " "), 100_000))
        assertNull(PdfToolRunner.validate(PdfTool.Watermark, PdfToolOptions(watermark = "Draft"), 100_000))
    }
}
```

- [ ] **Step 2: Run the tests and see them fail**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.prempoddar.oaf.pdf.PdfToolRunnerTest --offline`
Expected: FAIL, `PdfToolRunner` unresolved.

- [ ] **Step 3: Implement the pure parts**

`PdfToolRunner.outputName`:

```kotlin
fun outputName(tool: PdfTool, source: String): String {
    val stem = source.substringBeforeLast('.', source)
    val suffix = when (tool) {
        PdfTool.Compress -> "_compressed"
        PdfTool.Protect -> "_protected"
        PdfTool.Unprotect -> "_unlocked"
        PdfTool.Watermark -> "_watermarked"
        PdfTool.Flatten -> "_flattened"
        PdfTool.Split -> "_pages"
        PdfTool.Combine -> "_combined"
    }
    return "$stem$suffix.pdf"
}
```

`PdfToolRunner.validate` returns a message for: Protect with a password outside 6..128 printable characters; Compress with `targetBytes` outside `PdfCompression.validTarget`; Watermark with a blank text; Combine with fewer than 2 files; any tool with no files. Return null when valid.

`PdfJson.kt`:

```kotlin
internal fun toJson(value: Any?): Any = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply { for ((k, v) in value) if (v != null) put(k.toString(), toJson(v)) }
    is Iterable<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    else -> value
}

internal fun execute(session: MobileSession, tool: String, args: Map<String, Any?>): JSONObject =
    JSONObject(session.execute(tool, toJson(args).toString()))
```

Move the private `toJson` from `ImagesToPdf.kt` to `PdfJson.kt` and make `ImagesToPdf` use it. Keep the same behavior.

- [ ] **Step 4: Implement the engine calls**

In `PdfToolRunner.run`, use one `MobileSession` and close it in `finally`. Copy each URI to a cache file with its display name.

Open files with the typed session call, not the `doc_open` tool: only `session.open(path, password)` reports `MobileException.NeedsPassword` and `WrongPassword`, so the screen can ask instead of showing a generic failure.

```kotlin
val info = try {
    session.open(path, password)
} catch (e: MobileException.NeedsPassword) {
    return PdfToolResult.PasswordNeeded(index, wrong = false)
} catch (e: MobileException.WrongPassword) {
    return PdfToolResult.PasswordNeeded(index, wrong = true)
}
val doc = info.id
```

Then use `doc.toLong()` in tool arguments and `session.close(doc, true)` in `finally`.

- Compress: open; for a preset use `PdfCompression.preset(level)`, for a custom target try `PdfCompression.attempts()` in order. Each attempt calls `doc_optimize` to a temporary file with `color` and `gray` set to `{ downsample: true, ppi, above_ppi, compression: "jpeg", quality }`. Keep the first at or under `targetBytes`, then move it to `FileOps.freeName(outputDir, outputName(tool, source))`. If none fit, delete them and return `Failed` with the smallest size, formatted with `Formatter.formatShortFileSize(context, smallest)`.
- Protect: open; if `info.encrypted` return `Failed("This PDF already has a password. Remove it first.")`. Otherwise `doc_protect` with `open_password = newPassword`, then `doc_save` to the output with `full = true`.
- Unprotect: open with `ownerPassword ?: password`; if `info.encrypted` is false return `Failed("This PDF has no password.")`. Then `doc_unprotect`, `doc_save` to the output with `full = true`. If `doc_unprotect` throws a message containing "owner password", return `PasswordNeeded(0, wrong = options.ownerPassword != null, owner = true)`; the screen asks for the permissions password and retries with `ownerPassword` set.
- Combine: check each file with `doc_combine_check` using `options.passwords.getOrNull(index)`; return `PasswordNeeded(index, wrong = false)` for `password`, `PasswordNeeded(index, wrong = true)` for `wrong_password`, `PasswordNeeded(index, owner = true)` for `not_permitted` (the screen asks once for the permissions password and gives up on a second), and `Failed` naming the file for `unreadable`; then `doc_combine` with `paths`, `passwords`, `out`.
- Split: open, `doc_split` with `every = 1` and a new folder `<stem>_pages` under `outputDir`; collect the PDFs written there. Return `Failed` if there are none.
- Watermark: open, `doc_watermark` with `text = watermark`, `doc_save` to the output with `full = true`.
- Flatten: open, `doc_flatten` with `comments = true`, `fields = true`, `doc_save` to the output with `full = true`.

The screen's retry after `PasswordNeeded(owner = true)` sets `ownerPassword`; after `PasswordNeeded(owner = false)` it sets `password`. For Combine, both go into `passwords[index]`. Use `FileOps.freeName(dir, outputName(...))` so an existing file is not overwritten. Do not call `announce` from the runner; the screen calls it on the files in `Saved` so the media index and OAF's lists see them.

- [ ] **Step 5: Run the tests and build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:testDebugUnitTest :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/prempoddar/oaf/pdf/PdfToolRunner.kt app/src/main/java/com/prempoddar/oaf/pdf/PdfJson.kt app/src/main/java/com/prempoddar/oaf/pdf/ImagesToPdf.kt app/src/test/java/com/prempoddar/oaf/pdf/PdfToolRunnerTest.kt
git commit -m "PDF: one-shot tools for files picked from Tools"
```

---

### Task 9: The PDF tools group

**Files:**
- Create: `app/src/main/java/com/prempoddar/oaf/ui/pdf/PdfToolScreen.kt`
- Modify: `app/src/main/java/com/prempoddar/oaf/ui/browser/FilesHome.kt:97` (`HomeTarget`) and `:250` (Tools group)
- Modify: `app/src/main/java/com/prempoddar/oaf/MainActivity.kt:122` (`go`) and the `NavHost` block
- Test: emulator

**Interfaces:**
- Consumes: `PdfTool`, `PdfToolOptions`, `PdfToolRunner`, `PdfToolResult` from Task 8.
- Produces: `HomeTarget.PdfToolTarget(val tool: PdfTool)` and route `pdftool/{tool}`.

- [ ] **Step 1: Add the group and route**

In `FilesHome.kt`, split the Tools group:

```kotlin
SettingsGroup("PDF tools") {
    SettingsRow("Scan to PDF", "Pages from the camera, straightened and cleaned", Icons.Rounded.DocumentScanner, onClick = scan) { Chevron() }
    SettingsRow("Pictures to PDF", "Choose photos; each becomes a page", Icons.Rounded.PictureAsPdf, onClick = { picturesToPdf.launch(...) }) { Chevron() }
    SettingsRow("Compress", "Make a PDF smaller, or hit a size", Icons.Rounded.Compress, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Compress)) }) { Chevron() }
    SettingsRow("Set password", "Lock a PDF with a password", Icons.Rounded.Lock, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Protect)) }) { Chevron() }
    SettingsRow("Remove password", "Save an unlocked copy", Icons.Rounded.LockOpen, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Unprotect)) }) { Chevron() }
    SettingsRow("Combine", "Join PDFs into one", Icons.Rounded.MergeType, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Combine)) }) { Chevron() }
    SettingsRow("Split", "One file per page", Icons.Rounded.CallSplit, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Split)) }) { Chevron() }
    SettingsRow("Watermark", "Stamp text over the pages", Icons.Rounded.BrandingWatermark, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Watermark)) }) { Chevron() }
    SettingsRow("Flatten", "Bake forms and comments into the page", Icons.Rounded.Layers, onClick = { onGo(HomeTarget.PdfToolTarget(PdfTool.Flatten)) }) { Chevron() }
}
SettingsGroup("Tools") {
    // Batch pictures, Network, Share over Wi-Fi, Apps, Storage, Bin stay here
}
```

Use icons that exist in `androidx.compose.material.icons.rounded`. Replace any missing one with the closest existing icon. Add `import com.prempoddar.oaf.pdf.PdfTool` to `FilesHome.kt` so the rows can name the tools.

Add to `HomeTarget`: `data class PdfToolTarget(val tool: com.prempoddar.oaf.pdf.PdfTool) : HomeTarget`.

In `MainActivity.go`:

```kotlin
is HomeTarget.PdfToolTarget -> nav.navigate("pdftool/${t.tool.name}")
```

In the `NavHost`:

```kotlin
composable("pdftool/{tool}") { e ->
    PdfToolScreen(
        tool = com.prempoddar.oaf.pdf.PdfTool.valueOf(e.arguments!!.getString("tool")!!),
        onBack = back,
    )
}
```

- [ ] **Step 2: Build the tool screen**

`PdfToolScreen(tool: PdfTool, onBack: () -> Unit)`:

- A `PdfTool.title` extension in `PdfToolScreen.kt` gives the same names as the Tools rows ("Compress", "Set password", "Remove password", "Combine", "Split", "Watermark", "Flatten").
- `ViewerScaffold(title = tool.title, autoHide = false, onBack = onBack)`.
- A scrollable column with a file card. For `Combine`, a multi-file picker (`OpenMultipleDocuments`, 2..12); for the rest, one file (`OpenDocument`). Read the display name with `OpenableColumns.DISPLAY_NAME` and the size with `OpenableColumns.SIZE`.
- Options:
  - Compress: three preset rows plus Custom with a number field and KB/MB switch. Use `PdfCompression.validTarget`.
  - Protect: two password fields with the 6..128 printable rule.
  - Unprotect: one optional password field.
  - Combine: the list of chosen files with remove buttons and an "Add files" row.
  - Split: no options.
  - Watermark: a text field.
  - Flatten: no options.
- A `BigButton` at the bottom, disabled while the input is invalid or a run is in progress.
- On run, launch a coroutine with `Dispatchers.IO` calling `PdfToolRunner.run`. Show a blocking "Working..." dialog.
- On `PasswordNeeded`, show a password dialog naming the file. Retry with `ownerPassword` set when `owner` is true, otherwise with `password`; for Combine, replace `passwords[index]`. Keep a screen-local `askedOwner: Set<Int>`; a second `PasswordNeeded(owner = true)` for the same Combine index means the file cannot be added, so show `Failed("X could not be added.")` instead of asking again.
- On `Saved`, call `announce(context, file)` for each file, then show a result dialog with the file name(s), "Open" (`openWith`) and "Share" (`shareAll`).
- On `Failed`, show an `AlertDialog` with the message.

- [ ] **Step 3: Build**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleDebug --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Check every row on the emulator**

1. Compress a PDF with a preset and with a custom size. The saved copy opens and has the expected size.
2. Set password on a PDF, then open it. It asks for the password.
3. Remove password on that copy. The new copy opens without a password.
4. Combine two PDFs, including one with a password. The result has all pages.
5. Split a 3-page PDF. The folder has three files.
6. Watermark a PDF with "DRAFT". The pages show it.
7. Flatten a form PDF. The fields are no longer editable.
8. Pick a non-PDF or a file that needs a password. The screen asks for the password or says the file cannot be used; it does not crash.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/prempoddar/oaf/ui/pdf/PdfToolScreen.kt app/src/main/java/com/prempoddar/oaf/ui/browser/FilesHome.kt app/src/main/java/com/prempoddar/oaf/MainActivity.kt
git commit -m "Tools: one group for the PDF tools"
```

---

### Task 10: Full verification and release build

**Files:**
- No source changes unless a check fails.
- Update: `.superpowers/sdd/2026-12-01-pdf-tools-and-viewer-fixes/progress.md`

- [ ] **Step 1: Run the Kotlin tests**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:testDebugUnitTest --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 2: Run the Rust tests**

Run: `cargo test -p pdfcraft-annot -p pdfcraft-automation -p pdfcraft-engine`
Expected: all pass.

- [ ] **Step 3: Build the release APK**

Run: `JAVA_HOME=~/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew :app:assembleRelease --offline`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Verify the APK contents**

Run:

```bash
unzip -l app/build/outputs/apk/release/app-release.apk | grep -E "libpdfcraft_android.so|libjnidispatch.so|PdfCraft/(NOTICE|ATTRIBUTION)"
```

Expected: both libraries and both licence files are listed.

- [ ] **Step 5: Full emulator pass**

Use the 3-page test PDF, an encrypted PDF, and an image-heavy PDF. Check all eight requests:

1. A new file appears in an open folder without leaving it.
2. Back from an edited PDF offers Save / Discard / Cancel.
3. Scan adds pages to the open PDF.
4. Photos or a PDF file can be added as new pages.
5. Combine asks for a password and adds the protected file.
6. Remove password writes an unlocked copy.
7. Compress to a custom KB or MB size works, and an unreachable target writes nothing.
8. Every PDF tool is in the Tools group and works on a picked file.

- [ ] **Step 6: Record the result**

Update `.superpowers/sdd/2026-12-01-pdf-tools-and-viewer-fixes/progress.md` with the test results, APK size and digest, and any check that could not be run.

- [ ] **Step 7: Commit any final fixes**

```bash
git add -A
git commit -m "PDF: finish the tools and viewer fixes"
```

Do not push. Report the commit, the test results, and anything not verified.
