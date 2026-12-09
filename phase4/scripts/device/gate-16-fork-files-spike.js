// gate-16-fork-files-spike.js — FORK FILES PLAN, Phase 0 (device spike). Changes no app code.
//
// Step 0 (always): probe which routes the running server has. The plan needs the worktree routes
// (/api/worktree) and a session move (/api/session/:id/move). versions.lock pins 1.18.23, which has
// neither; the app calls /api/session/... routes, which a 1.18.23 server may not serve. The probe
// answers which server the phone really runs.
//
// Steps 1-6 run only when the probe finds both routes. They check the plan's facts on the device:
//   1 a worktree can be created from the project;   2 its uncommitted files;
//   3 a fork moved into it keeps its history and edits only the worktree;
//   4 a restore inside the moved fork changes only the worktree;
//   5 the original project is unchanged;           6 the worktree can be removed.
//
// Run against the device server (OPENCODE_BASE / OPENCODE_DIRECTORY, see gates-lib.js). The file
// checks read the disk, so run this on the device (Bun) or pass SPIKE_FILE_MODE=adb to skip them.
import { readFileSync, existsSync } from "fs"
import path from "path"
import { call, get, post, log, waitTurnComplete, toolParts, toolOutput } from "./gates-lib.js"

const DIR = process.env.OPENCODE_DIRECTORY || "/data/local/tmp/gates/project"
const FILE = "fork-spike.txt"
const results = []
const check = (name, ok, detail = "") => {
  results.push({ name, ok: !!ok, detail })
  log(`${ok ? "PASS" : "FAIL"} ${name}${detail ? " — " + detail : ""}`)
}
const fileText = (dir) => (existsSync(path.join(dir, FILE)) ? readFileSync(path.join(dir, FILE), "utf8") : null)

// ---- Step 0: probe ---------------------------------------------------------
const info = await get("/api/info")
log("server info HTTP " + info.status + " " + info.text.slice(0, 200))
const wt = await get("/api/worktree")
const haveWorktree = wt.status !== 404
check("probe: /api/worktree exists", haveWorktree, "HTTP " + wt.status)

const probeSession = await post("/api/session", { title: "fork-spike probe" })
const probeID = probeSession.ok ? JSON.parse(probeSession.text).data?.id : null
let haveMove = false
if (probeID) {
  const mv = await post(`/api/session/${probeID}/move`, { directory: DIR })
  haveMove = mv.status !== 404
  check("probe: /api/session/:id/move exists", haveMove, "HTTP " + mv.status)
} else {
  check("probe: session create (for move probe)", false, "HTTP " + probeSession.status)
}

if (!haveWorktree || !haveMove) {
  log("SPIKE_BLOCKED: the server lacks the routes the plan needs. Keep option C (chat-only fork) and update the plan.")
  process.exit(2)
}

// ---- Steps 1-6 -------------------------------------------------------------
const sessionRes = await post("/api/session", { title: "fork-spike original" })
const original = JSON.parse(sessionRes.text).data
const projectID = original.projectID
const shell = (sid, dir, command) =>
  call("POST", `/session/${sid}/shell`, { agent: "build", command }, { directory: dir })

// Prepare the original with two known states.
await shell(original.id, DIR, `printf '1\\n2\\n3\\n' > ${FILE}`)
await waitTurnComplete(original.id, { timeoutMs: 120000 })
await shell(original.id, DIR, `printf '1\\n2\\n3\\n4\\n5\\n6\\n' > ${FILE}`)
await waitTurnComplete(original.id, { timeoutMs: 120000 })

// 1. create a worktree
const created = await post("/api/worktree", { projectID })
const wtDir = created.ok ? JSON.parse(created.text).directory : null
check("1 worktree created", !!wtDir, wtDir ? wtDir : "HTTP " + created.status + " " + created.text.slice(0, 200))
if (!wtDir) process.exit(1)

// 2. does the worktree carry the uncommitted file?
const wtText = fileText(wtDir)
check("2 worktree has uncommitted files", wtText !== null && wtText.includes("6"), JSON.stringify(wtText))

// 3. fork before the last prompt, move the fork into the worktree, edit there
// Fork before the original's LAST prompt, so the fork has an earlier file state to restore to.
const origMsgs = JSON.parse((await get(`/session/${original.id}/message`)).text)
const origUsers = origMsgs.filter((m) => (m.info ?? m).role === "user")
const lastPrompt = origUsers[origUsers.length - 1]
const fork = await post(`/api/session/${original.id}/fork`, { before: (lastPrompt.info ?? lastPrompt).id })
const child = fork.ok ? JSON.parse(fork.text).data : null
if (child) {
  await post(`/api/session/${child.id}/move`, { directory: wtDir })
  await shell(child.id, wtDir, `printf 'fork edit\\n' >> ${FILE}`)
  await waitTurnComplete(child.id, { timeoutMs: 120000 })
  const forkEdited = fileText(wtDir)
  check("3 fork edits the worktree file", forkEdited && forkEdited.includes("fork edit"), JSON.stringify(forkEdited))
  // 4. restore inside the fork: back to before its own edit
  const msgs = await get(`/session/${child.id}/message`, { directory: wtDir })
  const user = JSON.parse(msgs.text).filter((m) => (m.info ?? m).role === "user").pop()
  if (user) {
    await post(`/api/session/${child.id}/revert/stage`, { messageID: (user.info ?? user).id }, { directory: wtDir })
  }
  const afterRestore = fileText(wtDir)
  check("4 restore in fork changes the worktree file", afterRestore !== null && !afterRestore.includes("fork edit"), JSON.stringify(afterRestore))
} else {
  check("3 fork created", false, "HTTP " + fork.status + " " + fork.text.slice(0, 200))
}

// 5. the original is unchanged by the fork work
const origText = fileText(DIR)
check("5 original project unchanged", origText !== null && origText.includes("6") && !origText.includes("fork edit"), JSON.stringify(origText))

// 6. remove the worktree
const removed = await call("DELETE", "/api/worktree", { projectID, directory: wtDir, force: true })
check("6 worktree removed", removed.ok && !existsSync(wtDir), "HTTP " + removed.status)

const failed = results.filter((r) => !r.ok)
log(JSON.stringify({ spike: "fork-files-phase0", ok: failed.length === 0, results }, null, 2))
process.exit(failed.length === 0 ? 0 : 1)
