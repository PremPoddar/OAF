# Image editor revamp and metadata editing: design

## Goal

Make the image editor feel like a proper photo editor: evenly spaced controls, a compact tool panel that
leaves the picture large, metadata editing for date, location and caption, copying date and location from
another image or video, and an App website link in About.

## Decisions

1. **Shell.** Top bar has close, undo, redo, hold to compare and save. The preview sits on a dark canvas
   with a size badge. Below it, a compact options dock with a fixed maximum height scrolls inside itself,
   so the picture never gets squeezed by tall controls. The tool rail uses equal fixed-width slots.
   Landscape puts the options dock to the right of the preview.
2. **Controls.** Each tool panel uses the same 16 dp side margins and spacing. Adjust splits into Light,
   Colour and Tint so at most two sliders show at once. Sliders show their value beside the label.
   Filters use a thumbnail row and a consistent Reset/Apply pair. Crop, Draw, Blur, Frame and Resize use
   aligned rows and full-width primary actions.
3. **Redo.** Edits keep both undo and redo stacks. A new edit clears redo. Undo and redo are plain icon
   buttons in the top bar.
4. **Metadata tool.** A new Metadata tool opens a task sheet with taken date and time pickers, latitude
   and longitude fields, a caption field, clear actions, read-only file details and a button to copy
   date, time and location from another image or video. The sheet accepts no half location: either both
   coordinates are valid or both are empty.
5. **Metadata model.** `ImageMetadata` holds an optional local date and time, optional latitude and
   longitude, and an optional caption. Reading and writing use AndroidX ExifInterface for JPEG, PNG and
   WebP. When copying from another file, images are read with ExifInterface and videos with
   MediaMetadataRetriever (date, and location on Android 11 and newer).
6. **Saving.** The save sheet uses the same task-sheet style. Format is a segmented bar, file size and
   quality stay as they are, and the details toggle now applies to all three formats. If the metadata
   form was changed, the edited date, location and caption are always written to the saved copy. Other
   original camera details are copied only when the toggle is on. A failure to write edited metadata
   fails the save instead of silently dropping it.
7. **About link.** About gets an App website row linking to https://prempoddar.is-a.dev/OAF/.

## Constraints

- minSdk 29, targetSdk 36, Kotlin and Compose. No new dependencies or permissions.
- Pixel operations keep their existing behavior and signatures.
- Saving still writes a new copy and never changes the original.
- No AI attribution in code, docs or commits. No em or en dashes in prose. Commit only, do not push.

## Non-goals

- Map or place-name search, current-location lookup, or editing metadata on videos.
- Editing metadata on formats other than JPEG, PNG and WebP.
- New pixel tools beyond the existing crop, adjust, filters, draw, blur, shape, frame, resize and smart
  tools.

## Architecture

- `edit/ImageMetadata.kt`: metadata data class, pure parsers and formatters, ExifInterface read, write and
  copy helpers, video metadata reader. Pure functions are unit tested.
- `ui/edit/ImageEditorControls.kt`: tool enum, top bar, tool rail, options dock shell, compact slider,
  choice row and hold button.
- `ui/edit/MetadataSheet.kt`: metadata task sheet, date and time pickers, coordinate validation view and
  file picker trigger.
- `ui/edit/ImageEditor.kt`: editor state, redo stack, preview interactions, per-tool panels, save sheet
  and save pipeline.
- `ui/design/AppearanceScreen.kt`: App website row in About.
- `ui/design/Components.kt`: optional size on `Swatch` so editor colour dots stay compact.

## Risks

- Video containers vary in how they store capture date and location. The reader accepts the common MP4
  and ISO 6709 forms and reports when nothing usable is found.
- EXIF in PNG and WebP is less widely understood by old viewers, even though AndroidX writes it.
- Re-encoding strips other metadata, so keeping original camera details depends on the save toggle as
  before.
