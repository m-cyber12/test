# Design rules

This is the rule for every new screen, sheet, dialog, and control in the app. It was set on 2026-12-15 from the
worktree sheet and the model selector. Existing sections will be moved to these rules later, one at a time. Until
then, a section that is not yet migrated keeps its look. New work does not copy it.

The reference implementations are `ui/projects/WorktreesSheet.kt` (sheet, rows, cards, dropdowns, motion) and
`ui/chat/ModelSetupSheet.kt` (the sheet surface, `sheetSurface()`).

## 0. The two core rules

- **Transition.** Nothing the user sees may jump. A page change slides, a section opens or closes, a row appears,
  moves, or leaves, a menu opens from its anchor, a dialog fades and scales in, and a state colour changes over time.
  When something is removed, it leaves with its exit animation first, and only then is the data removed. A failed
  action brings it back the same way.
- **Animation.** Motion gives each transition its meaning. It is finite and short (160 to 280 ms). A control that starts
  work reacts to the press: Refresh spins one full turn on every screen that has it. No infinite animation in `ui/`.

## 1. Sheets and dialogs

- Use a `Dialog` pinned to the bottom of the screen, with `usePlatformDefaultWidth = false`. Do not use
  `ModalBottomSheet`: it drags whenever a scroll reaches its edge, and this Material version cannot turn that off.
- Top corners 28 dp. Background `sheetSurface()`. A 1 dp `ChatTheme.chat.toolBorder` edge.
- Do not add a drag handle unless it drags the sheet. A handle that does nothing is removed.
- The sheet slides up and fades in on open (about 280 ms slide, 220 ms fade). On close it slides down first, and
  only then runs what the close was for (for example, opening a chat).
- Pad content 20 dp from the sides. Put the title on the left, and the actions on the right in circle buttons.

## 2. Colour

- Colours come from `ChatTheme.chat` and `sheetSurface()` only. Do not write hex colours in a screen.
- Two status colours are named in the file that uses them: active green and destructive red. Destructive actions
  are the red Delete item of a row's menu, and the red Delete button of their confirmation. Errors use
  `MaterialTheme.colorScheme.error`.
- The selected item is marked with a gold border at 40 % alpha and a gold tile for its icon.

## 3. Shapes and surfaces

- Cards and rows: 20 dp corners, 1 dp `toolBorder`, 14 dp inner padding.
- Icon tile: 42 dp square, 12 dp corners.
- Circle buttons (header actions): 40 dp circle, `toolContainer` fill, no border, 24 dp icon. A drawable whose glyph fills
  its box is drawn at 20 dp so it reads the same size as the Material glyphs.
- Pills: capsule. A status pill is green at 14 % alpha. A neutral tag uses `toolContainer` with a `toolBorder` edge.
- Fields and dropdowns: 52 dp high, 16 dp corners.
- The primary action is a 52 dp capsule with the gold gradient (`goldBright` to `goldDeep`) and dark ink text. When it
  is disabled it becomes `toolContainer` with muted text. Create worktree and the pull request buttons use it.

## 4. Type

- Sheet title 20 sp, medium. Section label 12 sp, medium, `onToolContainer`. Row title 15 sp, medium.
- Body and notices 13 sp. Helper text 12 sp, muted.
- Paths, folder names, commit ids, and branch names use the monospace family (11 sp for paths).

## 5. Motion

- Motion is finite. No infinite animation in `ui/` (the static check enforces this).
- State changes animate: a section expands and shrinks, a row fades and expands in, and a removed row fades out
  before it leaves the list. A failed removal brings the row back.
- Durations: 160 to 280 ms for expand and fade, 220 ms for colour and icon changes, 600 ms for the Refresh spin.
- A header icon that toggles state rotates to show the change (Add turns into a cross while its section is open).
  Refresh spins one full turn per tap.

## 6. Lists and scrolling

- Put everything below the header inside one `LazyColumn` that takes the remaining height (`weight(1f)`). Sections
  are items in that list, so long lists scroll.
- Never wrap a `LazyColumn` in a scrolling `Column`. Never let a dropdown menu be taller than the screen. Menus scroll.
- Menus match the width of the field that opens them.

## 7. Behaviour

- A row that continues work (for example, opening a chat in a worktree) closes the sheet with its exit animation.
- Show the state the user can act on. Active is the folder the open chat runs in. It must survive a refresh of the
  session list (see `OpenCodeRepository.folderSessions`).
- A worktree row opens its menu on a long press: Details (changed files and their changes) and Delete. The menu is the
  chat menu's (`ChatMenuItem`).
- Destructive actions ask for confirmation. The confirmation is a short card in the sheet's surface, with Cancel and a red
  Delete (`ConfirmDeleteDialog`). Only a removal that needs force (uncommitted work) uses an `AlertDialog`.

## 8. Accessibility and test tags

- Every icon-only control has a `contentDescription`. Decorative icons use `clearAndSetSemantics { }`.
- Every control a test may drive gets a `testTag`. Use the screen prefix, for example `worktree_chat_<index>`.
- `phase6/scripts/check-ui-a11y.py` must report zero findings before a UI change is pushed.

## 9. Icons

- Use Material core icons (`Icons.Filled.*`) or the drawables in `res/drawable/`. Do not add a new icon set.
- Drawables are outlined, 24 dp, with a viewport of 24, and tinted at runtime.

## 10. Migration

Screens outside the reference implementations keep their current look until the owner picks them for migration.
They include the chat drawer, Settings, the Projects list, Changes, and Terminal. The owner sets the order.

Migrating one section means: adopt sections 1 to 8 for that section only, keep its behaviour, and add a test tag for
each control it had before.
