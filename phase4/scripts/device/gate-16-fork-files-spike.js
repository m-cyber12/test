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
import { call, get, post, log, promptAsync, waitTurnComplete } from "./gates-lib.js"

const DIR = process.env.OPENCODE_DIRECTORY || "/data/local/tmp/gates/project"
const FILE = "fork-spike.txt"
const results = []
const check = (name, ok, detail = "") => {
  results.push({ name, ok: !!ok, detail })
  log(`${ok ? "PASS" : "FAIL"} ${name}${detail ? " — " + detail : ""}`)
}
const fileText = (dir) => (existsSync(path.join(dir, FILE)) ? readFileSync(path.join(dir, FILE), "utf8") : null)

// ---- Step 0: probe ---------------------------------------------------------
// A status tells three things apart: 401/403 = the server wants the password (not a verdict on routes),
// 404 = the route is missing, anything else = the route exists. Only 404 means "missing".
const authHelp =
  "AUTH_REQUIRED: the server rejected the request (HTTP %s). The device server has its own password. " +
  "Set OPENCODE_SERVER_PASSWORD (and OPENCODE_SERVER_USERNAME if it is not 'opencode') to the server's values, then run again. " +
  "No route was checked."
const isAuth = (st) => st === 401 || st === 403
const exists = (st) => st !== 404 && !isAuth(st)

const info = await get("/api/info")
log("server info HTTP " + info.status + " " + info.text.slice(0, 200))
if (isAuth(info.status)) {
  log(authHelp.replace("%s", info.status))
  process.exit(3)
}

const wt = await get("/api/worktree")
if (isAuth(wt.status)) {
  log(authHelp.replace("%s", wt.status))
  process.exit(3)
}
check("probe: /api/worktree exists", exists(wt.status), "HTTP " + wt.status)

const probeSession = await post("/api/session", { title: "fork-spike probe" })
if (isAuth(probeSession.status)) {
  log(authHelp.replace("%s", probeSession.status))
  process.exit(3)
}
const probeID = probeSession.ok ? JSON.parse(probeSession.text).data?.id : null
let haveMove = false
if (probeID) {
  const mv = await post(`/api/session/${probeID}/move`, { directory: DIR })
  haveMove = exists(mv.status)
  check("probe: /api/session/:id/move exists", haveMove, "HTTP " + mv.status)
} else {
  check("probe: session create (for move probe)", false, "HTTP " + probeSession.status + " " + probeSession.text.slice(0, 200))
  process.exit(1)
}

const missing = []
if (wt.status === 404) missing.push("/api/worktree")
if (!haveMove) missing.push("/api/session/:id/move")
if (missing.length) {
  log("ROUTES_MISSING (HTTP 404): " + missing.join(", ") + ". The plan's worktree option cannot run on this server. Decide next steps with the owner.")
  process.exit(2)
}

// ---- Steps 1-6 -------------------------------------------------------------
// The restore only looks at assistant replies (upstream revert.ts plan), and a shell command makes no
// assistant reply. So every file change here is an agent prompt, which needs a model on the device
// (the same fixture the other gates use: gates-lib promptAsync + waitTurnComplete).
const sessionRes = await post("/api/session", { title: "fork-spike original" })
const original = JSON.parse(sessionRes.text).data
const projectID = original.projectID
const lastUserId = (msgs) => {
  const users = msgs.filter((m) => (m.info ?? m).role === "user")
  const u = users[users.length - 1]
  return u ? (u.info ?? u).id : null
}
const messagesOf = async (sid, dir) => JSON.parse((await get(`/session/${sid}/message`, { directory: dir })).text)

// Two known states: the original gets "1 2 3" in prompt 1, then "1..6" in prompt 2.
await promptAsync(original.id, `Write exactly these lines to ${FILE}, nothing else: 1 2 3 (one per line).`)
await waitTurnComplete(original.id, { timeoutMs: 240000 })
await promptAsync(original.id, `Append exactly these lines to ${FILE}, nothing else: 4 5 6 (one per line).`)
await waitTurnComplete(original.id, { timeoutMs: 240000 })

// 1. create a worktree
const created = await post("/api/worktree", { projectID })
const wtDir = created.ok ? JSON.parse(created.text).data?.directory ?? JSON.parse(created.text).directory : null
check("1 worktree created", !!wtDir, wtDir ? wtDir : "HTTP " + created.status + " " + created.text.slice(0, 200))
if (!wtDir) process.exit(1)

// 2. does the worktree carry the uncommitted file?
const wtText = fileText(wtDir)
check("2 worktree has the project's uncommitted files", wtText !== null && wtText.includes("6"), JSON.stringify(wtText))

// 3. fork before the LAST prompt, move the fork into the worktree, edit there with a prompt
const fork = await post(`/api/session/${original.id}/fork`, { before: lastUserId(await messagesOf(original.id)) })
const child = fork.ok ? JSON.parse(fork.text).data : null
if (child) {
  const mv = await post(`/api/session/${child.id}/move`, { directory: wtDir })
  check("3a fork moved into the worktree", mv.status >= 200 && mv.status < 300, "HTTP " + mv.status)
  await promptAsync(child.id, `Append exactly this line to ${FILE}: fork edit`)
  await waitTurnComplete(child.id, { timeoutMs: 240000 })
  const forkEdited = fileText(wtDir)
  check("3b fork edits the worktree file", forkEdited && forkEdited.includes("fork edit"), JSON.stringify(forkEdited))
  // 4. restore inside the fork: back to before its own edit (to its last user prompt)
  const restoreTo = lastUserId(await messagesOf(child.id, wtDir))
  const st = await post(`/api/session/${child.id}/revert/stage`, { messageID: restoreTo })
  const afterRestore = fileText(wtDir)
  check("4 restore in the fork changes the worktree file", st.ok && afterRestore !== null && !afterRestore.includes("fork edit"), "HTTP " + st.status + " " + JSON.stringify(afterRestore))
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
