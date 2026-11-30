# PdfCraft viewer in OAF: five fixes

Follow-up to `2026-11-30-pdfcraft-viewer-in-oaf.md`. The viewer is PdfCraft's own; these are the
problems reported after it went in.

## 1. The back arrow leaves a blank screen

**Cause.** `ViewerScreen`'s top bar calls `vm.closeDocument()`, which sets `document = null`.
`AppRoot` then shows its `empty` slot, which in OAF is empty: a blank screen, and OAF's own list is
never reached.

**Fix.** The top bar's back goes through the host's `onClose` (`AppRoot` passes it to
`ViewerScreen`; PdfCraft's own default is `vm.closeDocument()`, so nothing changes there).
OAF's `onClose` saves the document and then goes back to its list.

The save has to finish before OAF leaves, or the navigation cancels it: `closeDocument` takes a
`then` callback, run once the document is closed (or after the read-only prompt is answered).
OAF's view model lives as long as the activity (as in PdfCraft), so the cleanup after the screen
goes away still runs.

## 2. Organize pages: back does nothing

**Cause.** `PagesScreen.back()` leaves organizing mode (`vm.organizing = false`) but keeps
`pagesOpen`, so the page grid stays on screen.

**Fix.** Back from the grid closes it, in organizing mode too.

## 3. Reordering pages into a chosen order

**Cause.** The grid only reorders by holding a page and dragging it, and the drop lands one page
too far when dragging down (`page_move`'s `to` is the position in the *result*, the code counted
as if it were counted before the move).

**Fix.** The drag puts the page where it was dropped. On top of that, "Move" in the organizing
bar opens a sheet: to the beginning, up, down, to the end, or to a page number.

## 4. The line width changes strokes already drawn

**Cause.** `DrawLayer` draws with the width set now and commits with the width set when the tool
is left, so every stroke of a session gets the last width.

**Fix.** Each stroke keeps the colour, opacity and width it was drawn with; the commit groups the
strokes by those.

## 5. The eraser: two modes, and shapes too

**Cause.** `comment_erase` only looks at ink comments (`subtype == "Ink"`), so the rectangle, oval
and arrow the shape tools draw are never erased.

**Fix.**
- The engine's `comment_erase` takes `mode`: `free` (rub out what the path crosses) or `object`
  (remove whole strokes). Shapes (Square, Circle, Line, Polygon, PolyLine) are removed when the
  path comes near their outline; they cannot be rubbed out in part, since their looks are drawn
  from their shape, not from a path.
- The Draw sub-toolbar has two erasers: the eraser (free) and a lasso (object).
