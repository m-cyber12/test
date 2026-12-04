# REV-01 and REV-02 device audit guide

Use a build from CI-green `bded4cbd` or later. Record every result in the table at the end. Read
`docs/progress/REV-AUDIT-2026-12-04.md` first, because it lists the known risks (F1 to F5).

## Before you start

- Use **Agent**, mode **Build**, in a project folder you can delete (for example a new empty project).
- Write down the model name shown in the header. Record which tool the model used for each edit (`edit`, `write` or
  `patch`). If the tool row shows no name, write "unknown".
- Test steps are numbered so you can refer to them in the results table.

## Setup prompts

**S-1 (creates a file).** Paste this as one prompt:

> Create a file named review_test.py. Line 1 is `def hello():`, line 2 is `    return "hello"`. Then add 40 comment lines,
> `# filler 1` to `# filler 40`, one per line. Then add `def goodbye():` and `    return "goodbye"`. Do not add anything else.

Expected: the Changes screen shows a **Created** card for review_test.py. It has no Keep or Reject, and it shows a line
count. It does not show as "changed".

**S-2 (two hunks in one change).** Paste this as one prompt:

> In review_test.py, change hello() to return "hi there" and change goodbye() to return "see you". Make both changes
> with one single edit to the file. Do not touch the filler lines.

Expected: one turn card for review_test.py with two hunks, one near the top and one near the bottom. Record the tool
used. If the model made two separate edits, that is still valid. Record it as "two calls" and go on.

**S-3 (adds lines after line 1).** Paste this as one prompt:

> In review_test.py, add the line `# added by agent` directly after `def hello():`. Change nothing else.

Expected: the hunk shows `def hello():` as a plain context line. It is not removed and not added again. Only
`# added by agent` is green (a `+` line).

## REV-01 checks

**R-1 (Keep and Reject per hunk).** On the S-2 card, tap **Reject** on the top hunk only.

Expected: only the top hunk's chips change. The bottom hunk keeps its state. The file's top reverts to the
pre-edit version (`def hello():` returns "hello" again).

**R-2 (toggle back).** Tap **Keep** on the same top hunk.

Expected: the top hunk is back to the agent's version. The bottom hunk is unchanged.

**R-3 (no animation on other hunks).** Tap Reject on the top hunk, then watch the bottom hunk.

Expected: only the tapped hunk animates. Tap Keep, then tap Reject straight away: a tap while that hunk is still writing is ignored, so tap again once it settles.

**R-4 (Reject survives leaving).** Reject the top hunk. Leave to Chat, then come back to Changes.

Expected: the top hunk still shows Reject.

**R-5 (survives restart).** Reject the top hunk. Force stop the app (Settings > Apps > Force stop). Reopen and
go to Changes.

Expected: the top hunk still shows Reject. (This tests the saved review state, not the comments.)

**R-6 (later edit above, F1).** This is the risk case. Use a new file to keep it clean:

1. Prompt: `Create file f1.txt with the lines "one", "two", "three", "four", "five", one per line.`
2. Prompt: `In f1.txt, change "two" to "TWO". Change nothing else.` (edit A). Do not open its card in Changes yet.
3. Prompt: `In f1.txt, add the lines "NEW-A", "NEW-B", "NEW-C" as the first three lines of the file.` (edit B)
4. Open Changes. Look at the card for edit A. Tap **Reject** on its hunk.

Expected (passes): edit A's hunk is rejected, and the file has "two" again with "NEW-A…NEW-C" still at the top.
Known result to expect until F1 is fixed: the tap shows "Not changed: the file changed since the agent's edit. Nothing
was written." Record the exact text shown.

Repeat R-6 with edit B first, then edit A (Reject the later one first). Record the result.

## REV-02 checks (line comments)

**C-1 (add a comment).** On the S-2 card, tap the bottom hunk's line `    return "see you"`. Type "use goodbye, friend"
and tap Add.

Expected: the comment appears under that line, and the button reads "Send 1 comment" (or the localized equivalent).

**C-2 (removed line has no comment).** Tap a removed line (red, starts with `-`).

Expected: nothing opens. Removed lines have no number.

**C-3 (comment survives leaving).** Leave to Chat and come back to Changes.

Expected: the comment is still under the same line.

**C-4 (comment survives a Reject elsewhere).** Reject the top hunk. Come back.

Expected: the comment is still under its line, with its number unchanged.

**C-5 (comment lost on force stop, F2).** Add a comment, then force stop the app and reopen Changes.

Expected under the current build: the comment is gone. Record it. This is the known gap F2, and it needs an owner
decision.

**C-6 (send reaches the agent, F4).** Add two comments on different hunks. Tap **Send 2 comments**.

Expected: the app opens Chat. The chat input now holds "Review of your last edit…" with a line per comment. Nothing
has been sent yet. Press **Send**.

Then send this prompt to check what the agent received:

> Before changing anything, quote the review comments you received, word for word, with their line numbers.

Expected: the agent quotes both comments with their line numbers and their quoted line text.

**C-7 (the revision is a new diff).** The agent should now revise the change. If it does not, ask:

> Revise review_test.py for the review comments and keep every other change.

Expected: a **new** turn card appears in Changes for the revision. The old card is unchanged, and the old card's
"Send comments" button is gone. The new card has its own Keep and Reject.

**C-8 (numbers after a Reject, F3).** Add a comment on a line in the bottom hunk, then Reject the top hunk. Tap
Send and read the draft.

Expected: the number in the draft is the number shown next to the line before the Reject. The line text is also quoted.
Record whether the number points to the same text in the file now. Read the file with the prompt:

> Show me lines 1 to 5 of review_test.py with their line numbers.

## Results table

Copy this into a note and fill it in.

| Step | Result (pass, fail, or the exact text) | Model and tool used | Notes |
|---|---|---|---|
| S-1 | | | |
| S-2 | | | |
| S-3 | | | |
| R-1 | | | |
| R-2 | | | |
| R-3 | | | |
| R-4 | | | |
| R-5 | | | |
| R-6 (edit A first) | | | |
| R-6 (edit B first) | | | |
| C-1 | | | |
| C-2 | | | |
| C-3 | | | |
| C-4 | | | |
| C-5 | | | |
| C-6 | | | |
| C-7 | | | |
| C-8 | | | |
