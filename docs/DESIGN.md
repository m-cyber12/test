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
- No dim from the window. A sheet is opened with `SheetDialog`, which switches off the dialog window's own dim. The
  window dim darkened the screen ahead of the sheet and kept it dark after the sheet had gone (owner, 2026-12-23). A
  `SheetScrim` in the sheet's own box fades a 50 % black layer with the sheet: 220 ms in, 180 ms out.

## 2. Colour

- Colours come from `ChatTheme.chat` and `sheetSurface()` only. Do not write hex colours in a screen.
- Two status colours are named in the file that uses them: active green and destructive red. Destructive actions
  are the red Delete item of a row's menu, and the red Delete button of their confirmation. Errors use
  `MaterialTheme.colorScheme.error`.
- The selected item is marked with a gold border at 40 % alpha and a gold tile for its icon.

## 3. Shapes and surfaces

- Cards and rows: 20 dp corners, 1 dp `toolBorder`, 14 dp inner padding.
- Lists keep 48 dp below their last item, so it never sits on the screen edge (2026-12-20, owner: a rule for every list).
- Icon tile: 42 dp square, 12 dp corners.
- Circle buttons (header actions): 40 dp circle, `toolContainer` fill, no border, 24 dp icon. A drawable whose glyph fills
  its box is drawn at 20 dp so it reads the same size as the Material glyphs.
- Pills: capsule. A status pill is green at 14 % alpha. A neutral tag uses `toolContainer` with a `toolBorder` edge.
- Fields and dropdowns: 52 dp high, 16 dp corners.
- The primary action is a 52 dp capsule with the gold gradient (`goldBright` to `goldDeep`) and dark ink text. When it
  is disabled it becomes `toolContainer` with muted text. Create worktree and the pull request buttons use it.
- Exception, by owner decision: the Welcome screen's Next stays a plain button, pinned at the bottom.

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
- Every confirmation uses one card, `ConfirmCard` (2026-12-19, owner): a rounded card on the sheet surface with an icon
  in a tinted disc, a title, a short body, an optional monospace line that names the thing (for example `wt-e4cf2b9e into
  master`), and two capsule buttons. Destructive ones are red; Merge takes the primary colour. Each one fades and scales
  in, and fades out before its answer runs. No system `AlertDialog` is used for a confirmation. Rename keeps its text
  field in an `AlertDialog`, since it is an input, not a confirmation.
- Deleting a worktree removes its folder, its branch, and the project's worktrees folder once it is empty. A branch with
  commits that master lacks is kept (`git branch -d` refuses), and the sheet says so, so no work is lost.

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

## 11. Dropdown fields, counts, tags and rows (2026-12-19, owner-approved)

- **Dropdown field.** The field and its list are one outlined element. The list opens inside the field's outline, under a 1 dp divider, at the field's exact width. There is no popup, so there is no side inset, no rounded list corners and no seam. Tapping the field opens or closes the list. The list fades and expands in the row timing (220 ms fade, 260 ms expand). It has no scroll of its own, so the sheet scrolls past it (2026-12-19, owner: the list's own scroll took the drag from the sheet). The arrow turns 180 degrees in 220 ms on open and back in the same time on close. Rows are rectangular with the same 14 dp text inset as the field.
- **Commit field.** It shows the commit name, then its tag: "Prompt N" (N counts oldest first, so the oldest prompt is "Prompt 1"). For the branch's current commit it shows the name and the "Latest" tag only. In the list, "Latest" sits to the right of the prompt tag.
- **Counts.** A count is a fixed 16 dp circle with a gold tint and 8 sp digits (2026-12-19, owner: smaller). Its digits are centred exactly: the text line is trimmed to the digits, with no font padding. The count sits 4 dp after its section title, so the two read as one label. Counts above 99 read "99+" in a smaller size, so the circle never stretches into a capsule.
- **Notices.** Every sheet notice uses the fork and restore bubble's surface (`SheetNotice`): green for a finished action, grey for information, red for a failure or refusal, and yellow while work runs. The tone is set where the notice text is set. Every bubble leaves after three seconds, with a fade and a shrink (2026-12-19, owner): the screen clears the text, and the slot animates out.
- **Commit menus.** A commit row shows its short id and its tags only, never the prompt text (2026-12-19, owner). Only prompt commits are listed. The app's own commits are not: its merges (Update branch, and a merged pull request), and its saves that are not the turn end (sheet open, create, pull request), which take the app's name. They take no number. Prompt numbers count the listed commits only, oldest first, within the source.
- **Start points.** The branch menu lists exactly the rows of "Existing Branches": the main checkout as master, and each worktree folder. Each has its own commits, from its HEAD back to master, and nothing from another source is shown.
- **Pull request fields.** The base and compare menus list the branches that a folder of the project has checked out (master first), and each worktree with no branch as itself. A branch whose worktree was removed is not listed (2026-12-19, owner: the fields must match the actual branches and worktrees).
- **Pull request pages.** The header and the body of the pull request sheet move together, in the same direction as the page: a page entered from the right leaves to the right when returned to (2026-12-19, owner).
- **Refresh on the pull request screen.** Its glyph is 27 dp, so it is the same height as the trash glyph beside it (2026-12-19, owner).
- **Files added by hand.** A worktree takes the commit's tree. Files that no commit holds (git-ignored files, and new files over 2 MB) are offered as one switch in the New worktree section, and copied only when it is on.
- **Status tags.** "Open" is green. "Merged" is purple (`MergedPurple`). Neither uses the gold accent.
- **Long-press menus.** A menu opens at the point of the long press, not at a fixed place on the row.
- **Projects (2026-12-30, owner).** A tap on a project opens or closes its chats and never selects it. A project moves to the top only when a message is sent in it, and its row then reads "Updated" with that time. Its long-press menu (Details, Rename, Export, Delete) opens at the press point. The chat count is a tag that appears only while the project is open, with the expansion triangle inside it. The header count fades out while the list is scrolled. The page has no History section. A search bar filters the projects by name, and a New project FAB opens the create form in a sheet. Create stays enabled for a name already in use: the project is saved with a number added, and no warning is shown. In Details, the open chat takes the drawer's selection style, with no border.
- **Rows.** The border of a row is drawn after its ripple, so a press never covers the border. Every card uses the same 1 dp border and 20 dp corners.
- **Paths.** A sheet shows a folder without the phone's storage root (`/storage/emulated/0`).
- **Diffs.** A file diff shows the diff only: git's file headers, hunk headers and "no newline" notes are left out. An added line has a green row and a removed line a red row, both at 16 % alpha (2026-12-19, owner). Each row shows its line number in the old file and in the new one; a removed line has no new number, so it cannot be commented. A long line wraps onto the next row, and does not scroll sideways.
- **Repository and branch pickers.** The GitHub repository and branch of the New project card open as bottom sheets (section 1), not as dropdown popups. The repository sheet has a name search (owner-approved). The branch sheet lists the branches of the chosen repository, its default first, and marks the default. Picking nothing creates the project on the default branch.
- **Selected names (2026-12-30, owner).** A chosen repository or branch shows its name alone, with no label. The name fades in where the placeholder was.
- **Deleting.** Removing a pull request from the phone asks first, with a card like the chat delete card. It removes the record only; branches and commits stay.

## 12. Notices (2026-12-23, owner-approved)

Every notice follows this structure. It applies to every new feature, and to any notice that is changed.

- **Where notices appear.** A notice is a bubble at the top right (one at a time, gone after three seconds), a progress
  bubble while work runs, or a sheet notice inside a sheet (`SheetNotice`). A status line under the composer is not a
  bubble.
- **Structure, in this order.** A feature's notices are listed as: *Progress*, then *Notices* (grouped by topic), then
  *Dialogs* (the confirm text), then *Inline* (text inside a sheet). A group the feature does not have is left out. The
  owner approves the list before any code is written.
- **Sentences.** Full sentences in sentence case, ending with a period. A progress message ends with "…". Use the curly
  apostrophe and quotes (’ “ ”). Do not start a notice with a prefix such as "Error:", "warning:" or the feature name.
- **Say what happened, then what is true now.** "Nothing was changed.", "Try again.", "Wait for the agent to finish, then
  restore."
- **Failures.** A plain sentence first, then the technical text: "Couldn’t save the copy. {details}". The target is the
  technical text behind a Details control. That control is not built yet, so the text follows the sentence today. Do
  not point to Diagnostics or to a log.
- **Counts.** Use Android plurals (`<plurals>` in `strings.xml`) for every count. Exception: notices made in
  `OpenCodeRepository`, which has no Android context. They use its private `countOf` until the repository is given a
  string source.
- **Where the text lives.** Text is defined once, in `strings.xml`. Repeated text uses the same key.
- **Tone.** Green (SUCCESS) for a finished action, grey (INFO) for information or a kept item, red (ERROR) for a failure
  or a refusal, yellow (PROGRESS) while work runs.
- **Check the copy against the code before approval.** Each sentence must match what the code does. For example, a
  sentence about keys must match where they are stored: the app's copy is in the Keystore, and OpenCode keeps its own
  copy in `auth.json` in app-private storage, which is not encrypted. "Saved securely" would be false.
- **New feature checklist.** (1) List the texts in the groups above. (2) The owner approves the list. (3) Implement with
  resources and plurals. (4) Test the text where it is built, when the text is built in code. (5) Check on a device that
  each bubble shows the right text in the right tone.
