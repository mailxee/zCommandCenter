// Manage Everything, desktop access (ARCHITECTURE §2.103). Served by the phone; every change goes
// straight to the phone's database through /api. Text from items is only ever set as text, never
// as HTML.
"use strict";

const S = {
  state: null,          // /api/state: tabs, schema
  tab: null,            // the tab shown
  list: null,           // /api/list of the tab
  lists: {},            // the last list of each tab, by type
  query: "",
  sel: null,            // { type, id } of the item in the editor
  item: null,           // /api/item of it
  form: null,           // the editor's fields as edited
  clean: null,          // JSON of the fields as loaded
  linkTo: null,         // "PLAN:12" for a new task added from a plan
  version: null,
  stale: false,         // the item changed on the phone while it was being edited
  online: true,
  showDone: load("showDone", true),
  folded: new Set(load("folded", [])),
  drag: null,           // the idea or plan being dragged: { id, below: Set of ids under it }
  schedView: null,      // the schedule shown on the Schedule tab
  rv: null,             // the Revise view's reader: { mode: "review" | "read", ... }
  decShown: load("decShown", "CURRENT"), // the Decisions tab's chip
};

function load(key, fallback) {
  try { const v = localStorage.getItem("me." + key); return v == null ? fallback : JSON.parse(v); } catch (e) { return fallback; }
}
function keep(key, value) {
  try { localStorage.setItem("me." + key, JSON.stringify(value)); } catch (e) { /* private window */ }
}

// DOM.
function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === "class") el.className = v;
    else if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
    else if (k === "value") el.value = v;
    else if (k === "checked") el.checked = !!v;
    else if (k === "indent") el.style.paddingLeft = v + "px"; // not a style attribute, which the page's policy refuses
    else el.setAttribute(k, v === true ? "" : v);
  }
  for (const kid of kids.flat()) {
    if (kid == null || kid === false) continue;
    el.append(kid instanceof Node ? kid : document.createTextNode(String(kid)));
  }
  return el;
}
const $ = (sel) => document.querySelector(sel);

function toast(text) {
  const t = h("div", { class: "toast" }, text);
  document.body.append(t);
  setTimeout(() => t.remove(), 3500);
}

// The phone.
class NeedsPairing extends Error {}

async function api(method, path, body) {
  let res;
  try {
    res = await fetch("/api/" + path, {
      method,
      credentials: "same-origin",
      headers: Object.assign({ "X-ME": "1" }, body instanceof Blob ? { "Content-Type": body.type || "application/octet-stream" } : body !== undefined ? { "Content-Type": "application/json" } : {}),
      body: body instanceof Blob ? body : body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch (e) {
    setOnline(false);
    throw new Error("The phone can't be reached. Is desktop access on, and the phone on this Wi-Fi?");
  }
  setOnline(true);
  const data = await res.json().catch(() => ({}));
  if (res.status === 401 && data.error === "pair") throw new NeedsPairing();
  if (!res.ok) throw new Error(data.error || ("The phone answered " + res.status));
  return data;
}

function setOnline(on) {
  if (S.online === on) return;
  S.online = on;
  const s = $(".top .status");
  if (s) { s.textContent = on ? "Connected to the phone" : "Can't reach the phone"; s.classList.toggle("off", !on); }
}

// Starting.
async function start() {
  try {
    S.state = await api("GET", "state");
  } catch (e) {
    if (e instanceof NeedsPairing) return showPairing();
    $("#app").replaceChildren(h("p", { class: "loading error" }, e.message));
    setTimeout(start, 4000);
    return;
  }
  S.version = S.state.version;
  const tabs = S.state.tabs.map((t) => t.type);
  // Revise is Think mode's last tab on the phone; here it follows the tabs whenever ideas or notes are shown.
  if (tabs.includes("IDEA") || tabs.includes("NOTE")) tabs.push("REVISE");
  S.tab = tabs.includes(load("tab", null)) ? load("tab", null) : tabs[0];
  layout();
  await openTab(S.tab);
  setInterval(poll, 3000);
}

function showPairing() {
  const input = h("input", { type: "text", inputmode: "numeric", maxlength: "7", placeholder: "123 456", autocomplete: "off" });
  const err = h("p", { class: "error" });
  const go = async (ev) => {
    ev.preventDefault();
    err.textContent = "";
    try {
      await api("POST", "pair", { code: input.value.replace(/\s/g, "") });
      start();
    } catch (e) {
      err.textContent = e.message;
    }
  };
  $("#app").replaceChildren(
    h("form", { class: "pair", onsubmit: go },
      h("h1", {}, "Pair this browser"),
      h("p", {}, "On the phone, open Settings › Desktop access and type the pairing code shown there. This browser is remembered afterwards."),
      input, err,
      h("button", { class: "primary", type: "submit" }, "Pair")));
  input.focus();
}

function layout() {
  const search = h("input", {
    type: "search", placeholder: "Search this tab  ( / )", value: S.query,
    oninput: (e) => { S.query = e.target.value; renderList(); },
  });
  $("#app").replaceChildren(
    h("div", { class: "shell" },
      h("header", { class: "top" },
        h("div", { class: "brand" }, "Manage Everything"),
        search,
        h("a", { class: "maplink", href: "/map/", target: "_blank", rel: "noopener", title: "The map, as on the phone, in a new tab (view only)" }, "Map ↗"),
        h("div", { class: "status" }, "Connected to the phone")),
      h("nav", {}, S.state.tabs.map((t) => h("button", { "data-tab": t.type, onclick: () => openTab(t.type) }, t.label)),
        S.state.tabs.some((t) => t.type === "IDEA" || t.type === "NOTE") && h("button", { "data-tab": "REVISE", onclick: () => openTab("REVISE") }, "Revise")),
      h("section", { class: "list" }),
      h("section", { class: "editor" }, h("p", { class: "empty" }, "Choose an item, or add one."))));
  document.addEventListener("keydown", (e) => {
    const typing = /INPUT|TEXTAREA|SELECT/.test(document.activeElement?.tagName || "");
    if ((e.ctrlKey || e.metaKey) && e.key === "s") { e.preventDefault(); if (S.form) save(); }
    else if (!typing && e.key === "/") { e.preventDefault(); search.focus(); }
    else if (!typing && e.key === "n" && S.tab !== "REVISE") { e.preventDefault(); openItem(S.tab, 0); }
    else if (e.key === "Escape" && document.activeElement === search) { search.value = ""; S.query = ""; renderList(); }
    else if (!typing && S.rv && readerKey(e)) e.preventDefault();
    else if (!typing && e.altKey && e.key.startsWith("Arrow") && S.sel && S.sel.type === S.tab && (S.tab === "PLAN" || S.tab === "IDEA")) {
      e.preventDefault();
      keyMove(e.key.slice(5));
    }
  });
  window.addEventListener("beforeunload", (e) => { if (dirty()) { e.preventDefault(); e.returnValue = ""; } });
}

async function openTab(type) {
  if (!confirmLeave()) return;
  S.tab = type;
  keep("tab", type);
  document.querySelectorAll("nav button").forEach((b) => b.classList.toggle("on", b.dataset.tab === type));
  await reloadList();
}

let listAsked = 0;

async function reloadList() {
  // Only the answer to the latest request is shown: an earlier one (another tab's, or older data) can arrive later.
  const asked = ++listAsked;
  const tab = S.tab;
  try {
    const list = await api("GET", tab === "REVISE" ? "revise" : "list/" + tab);
    S.lists[tab] = list;
    if (asked !== listAsked) return;
    S.list = list;
  } catch (e) {
    if (asked !== listAsked) return;
    if (e instanceof NeedsPairing) return showPairing();
    toast(e.message);
    return;
  }
  renderList();
}

async function poll() {
  if (document.hidden) return;
  let v;
  try { v = (await api("GET", "version")).version; } catch (e) { if (e instanceof NeedsPairing) showPairing(); return; }
  if (v === S.version) return;
  S.version = v;
  await reloadList();
  if (S.sel && S.sel.id !== 0) {
    if (dirty()) { S.stale = true; renderEditor(); }
    else await openItem(S.sel.type, S.sel.id, true);
  }
}

// Lists.
const tabOf = (type) => S.state.tabs.find((t) => t.type === type) || { label: type, singular: type };

function matches(item) {
  if (!S.query) return true;
  const words = S.query.toLowerCase().split(/\s+/).filter(Boolean);
  const text = [item.title, ...(item.lines || []), ...(item.meta || []), ...(item.tags || []).map((t) => "#" + t)].join(" ").toLowerCase();
  return words.every((w) => text.includes(w));
}

// As the phone orders them: by their place, then by title.
function byOrder(a, b) { return (a.order - b.order) || String(a.title).localeCompare(String(b.title), undefined, { sensitivity: "base" }); }

function renderList() {
  const box = $(".list");
  if (!box || !S.list) return;
  if (S.tab === "REVISE") return renderReviseList(box);
  const t = tabOf(S.tab);
  const done = ["TASK", "PLAN"].includes(S.tab);
  const bar = h("div", { class: "bar" },
    h("h2", {}, t.label),
    done && h("label", {}, h("input", { type: "checkbox", checked: S.showDone, onchange: (e) => { S.showDone = e.target.checked; keep("showDone", S.showDone); renderList(); } }), "Completed"),
    (S.tab === "PLAN" || S.tab === "IDEA") && h("button", { class: "link", title: "Expand all", onclick: () => foldAll(false) }, "Expand"),
    (S.tab === "PLAN" || S.tab === "IDEA") && h("button", { class: "link", title: "Collapse all", onclick: () => foldAll(true) }, "Collapse"),
    h("button", { class: "primary", onclick: () => S.tab === "BLOCK" ? newBlock(9 * 60) : openItem(S.tab, 0) }, "+ New"));
  const rows = h("div", { class: "rows" });
  let items = S.list.items.filter((i) => S.showDone || !done || !i.completed);
  if (S.tab === "DECISION") {
    rows.append(decisionChips(items));
    items = items.filter(decisionShown);
  }
  if (S.tab === "PLAN" || S.tab === "IDEA") tree(rows, items);
  else if (S.tab === "BLOCK") schedule(rows, items);
  else {
    let shown = items.filter(matches).sort(byOrder);
    if (S.tab === "TASK") shown = shown.sort((a, b) => (a.completed - b.completed) || byOrder(a, b));
    shown.forEach((i) => rows.append(row(S.tab, i, 0)));
  }
  if (S.tab === "DECISION" ? !rows.querySelector(".row") : !rows.children.length) rows.append(h("p", { class: "empty" }, S.query ? "Nothing matches." : "Nothing here yet."));
  // A reload after a change keeps the place in the list.
  const top = box.dataset.tab === S.tab ? box.scrollTop : null;
  box.replaceChildren(bar, rows);
  if (top != null) box.scrollTop = top;
  else if (S.tab === "BLOCK") { const first = rows.querySelector(".blk"); box.scrollTop = first ? Math.max(0, first.offsetTop - 40) : 6 * 60 * PX; }
  else box.scrollTop = 0;
  box.dataset.tab = S.tab;
}

function row(type, item, depth, opts = {}) {
  const sel = S.sel && S.sel.type === type && S.sel.id === item.id;
  const check = item.check;
  const lines = (item.lines || []).filter(Boolean);
  return h("div", {
    class: ["row", sel && "sel", (item.done || item.completed) && "done", item.priority && "prio-" + item.priority, opts.child && "child"].filter(Boolean).join(" "),
    indent: depth ? 8 + depth * 18 : null,
    onclick: () => openItem(type, item.id),
  },
  opts.fold || (S.tab === "PLAN" || S.tab === "IDEA" ? h("span", { class: "fold" }) : null),
  opts.handle,
  check && h("input", {
    type: "checkbox", checked: check.checked, title: check.negative ? "Missed today" : "Done",
    onclick: (e) => e.stopPropagation(),
    onchange: (e) => tick(type, item.id, e.target.checked),
  }),
  h("div", { class: "body" },
    h("div", { class: "title" }, item.title || "Untitled"),
    lines.length > 0 && h("div", { class: "sub" }, lines[0]),
    (item.meta || []).length > 0 && h("div", { class: "meta" }, item.meta.join(" · ")),
    (item.tags || []).length > 0 && h("div", {}, item.tags.map((t) => h("span", { class: "tag" }, "#" + t)))),
  opts.actions && h("div", { class: "acts" }, opts.actions));
}

// Dragging in the Plans and Ideas trees: the top or bottom of a row puts it before or after that row,
// the middle puts it under that row, last. The phone's own rules apply (nothing goes under itself).
function draggable(el, item, siblings, below) {
  el.draggable = true;
  el.addEventListener("dragstart", (e) => {
    S.drag = { id: item.id, below };
    e.dataTransfer.effectAllowed = "move";
    e.dataTransfer.setData("text/plain", String(item.id));
    el.classList.add("dragging");
  });
  el.addEventListener("dragend", () => { S.drag = null; el.classList.remove("dragging"); clearDrop(); });
  const zone = (e) => {
    const r = el.getBoundingClientRect();
    const y = (e.clientY - r.top) / r.height;
    return y < 0.28 ? "before" : y > 0.72 ? "after" : "inside";
  };
  el.addEventListener("dragover", (e) => {
    if (!S.drag || S.drag.below.has(item.id)) return;
    e.preventDefault();
    clearDrop();
    el.classList.add("drop-" + zone(e));
  });
  el.addEventListener("dragleave", () => el.classList.remove("drop-before", "drop-after", "drop-inside"));
  el.addEventListener("drop", (e) => {
    e.preventDefault();
    const drag = S.drag;
    clearDrop();
    if (!drag || drag.below.has(item.id)) return;
    const where = zone(e);
    if (where === "inside") {
      S.folded.delete(S.tab + ":" + item.id);
      keep("folded", [...S.folded]);
      return moveTo(drag.id, item.id, null);
    }
    const i = siblings.findIndex((x) => x.id === item.id);
    const before = where === "before" ? item.id : (siblings.slice(i + 1).find((x) => x.id !== drag.id) || {}).id || null;
    moveTo(drag.id, item.parentId || null, before);
  });
}

function clearDrop() {
  document.querySelectorAll(".drop-before, .drop-after, .drop-inside").forEach((x) => x.classList.remove("drop-before", "drop-after", "drop-inside"));
}

async function moveTo(id, parentId, before) {
  try { await api("POST", "move/" + S.tab + "/" + id, { parentId, before }); } catch (e) { toast(e.message); }
  await reloadList();
  if (S.sel && S.sel.type === S.tab && S.sel.id === id && !dirty()) await openItem(S.tab, id, true);
}

/** Alt+arrows on the open idea or plan: up and down among its siblings, right under the one above it, left out beside its parent. */
function keyMove(dir) {
  const items = S.list.items;
  const byId = new Map(items.map((i) => [i.id, i]));
  const me = byId.get(S.sel.id);
  if (!me) return;
  const parentOf = (i) => (i.parentId && byId.has(i.parentId) ? i.parentId : null);
  const siblings = items.filter((i) => parentOf(i) === parentOf(me)).sort(byOrder);
  const at = siblings.findIndex((i) => i.id === me.id);
  if (dir === "Up" && at > 0) moveTo(me.id, parentOf(me), siblings[at - 1].id);
  else if (dir === "Down" && at < siblings.length - 1) moveTo(me.id, parentOf(me), (siblings[at + 2] || {}).id || null);
  else if (dir === "Right" && at > 0) {
    S.folded.delete(S.tab + ":" + siblings[at - 1].id);
    moveTo(me.id, siblings[at - 1].id, null);
  } else if (dir === "Left" && parentOf(me) != null) {
    const parent = byId.get(parentOf(me));
    const uncles = items.filter((i) => parentOf(i) === parentOf(parent)).sort(byOrder);
    const p = uncles.findIndex((i) => i.id === parent.id);
    moveTo(me.id, parentOf(parent), (uncles[p + 1] || {}).id || null);
  }
}

function foldAll(collapse) {
  const ids = new Set(S.list.items.map((i) => i.parentId).filter(Boolean));
  for (const id of ids) { const key = S.tab + ":" + id; collapse ? S.folded.add(key) : S.folded.delete(key); }
  if (S.tab === "PLAN") for (const i of S.list.items) if ((i.tasks || []).length || (i.habits || []).length) { const key = "PLAN:" + i.id; collapse ? S.folded.add(key) : S.folded.delete(key); }
  keep("folded", [...S.folded]);
  renderList();
}

function tree(rows, items) {
  const byParent = new Map();
  const ids = new Set(items.map((i) => i.id));
  for (const i of items) {
    const p = i.parentId && ids.has(i.parentId) ? i.parentId : 0;
    if (!byParent.has(p)) byParent.set(p, []);
    byParent.get(p).push(i);
  }
  byParent.forEach((list) => list.sort(byOrder));
  // While searching: the matches and what is above them.
  let keepIds = null;
  if (S.query) {
    keepIds = new Set();
    const byId = new Map(items.map((i) => [i.id, i]));
    for (const i of items) {
      const linked = S.tab === "PLAN" ? [...(i.tasks || []).map((id) => S.list.tasks[id]), ...(i.habits || []).map((id) => S.list.habits[id])] : [];
      if (matches(i) || linked.some((x) => x && matches(x))) {
        for (let n = i; n; n = n.parentId ? byId.get(n.parentId) : null) keepIds.add(n.id);
      }
    }
  }
  // Everything under an item (itself included): where it can't be dropped.
  const under = (id) => {
    const out = new Set([id]);
    const stack = [id];
    while (stack.length) for (const k of byParent.get(stack.pop()) || []) if (!out.has(k.id)) { out.add(k.id); stack.push(k.id); }
    return out;
  };
  const walk = (parent, depth) => {
    for (const i of byParent.get(parent) || []) {
      if (keepIds && !keepIds.has(i.id)) continue;
      const key = S.tab + ":" + i.id;
      const tasks = S.tab === "PLAN" ? (i.tasks || []).map((id) => S.list.tasks[id]).filter((t) => t && (S.showDone || !t.completed)) : [];
      const habits = S.tab === "PLAN" ? (i.habits || []).map((id) => S.list.habits[id]).filter(Boolean) : [];
      const hasKids = (byParent.get(i.id) || []).length + tasks.length + habits.length > 0;
      const folded = !S.query && S.folded.has(key);
      const fold = h("button", {
        class: "fold", title: folded ? "Expand" : "Collapse",
        onclick: (e) => { e.stopPropagation(); folded ? S.folded.delete(key) : S.folded.add(key); keep("folded", [...S.folded]); renderList(); },
      }, hasKids ? (folded ? "▸" : "▾") : "");
      const actions = S.tab === "PLAN"
        ? [h("button", { class: "icon", title: "Add a task to this plan", onclick: (e) => { e.stopPropagation(); newLinked("TASK", "PLAN:" + i.id, i.title); } }, "+ task"),
          h("button", { class: "icon", title: "Add a plan under this one", onclick: (e) => { e.stopPropagation(); newChildPlan(i.id); } }, "+ plan")]
        : [h("button", { class: "icon", title: "Add an idea under this one", onclick: (e) => { e.stopPropagation(); newChildIdea(i.id); } }, "+ under")];
      const handle = !S.query && h("span", { class: "handle", title: "Drag to move (or Alt+arrows on the open one)" }, "⠿");
      const el = row(S.tab, i, depth, { fold, actions, handle });
      if (!S.query) draggable(el, i, byParent.get(parent), under(i.id));
      rows.append(el);
      if (folded) continue;
      for (const t of tasks) rows.append(row("TASK", Object.assign({ check: { checked: t.completed } }, t), depth + 1, { child: true, fold: h("span", { class: "fold" }) }));
      for (const hb of habits) rows.append(row("HABIT", hb, depth + 1, { child: true, fold: h("span", { class: "fold" }) }));
      walk(i.id, depth + 1);
    }
  };
  walk(0, 0);
}

function clock(m) { return m === 24 * 60 ? "24:00" : String(Math.floor(m / 60) % 24).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0"); }
const timeValue = (m) => String(Math.floor(m / 60) % 24).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0");

// The Schedule tab: one schedule at a time as a day, 0:00 to 24:00. Click an empty time to add a
// block there; drag a block to move it, or its bottom edge to change its end (in steps of 5 minutes).
const PX = 1.1; // pixels a minute
const DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

function schedule(rows, items) {
  const schedules = S.list.schedules || [];
  if (!schedules.some((x) => x.id === S.schedView)) S.schedView = (schedules.find((x) => x.active) || schedules[0] || {}).id;
  const sc = schedules.find((x) => x.id === S.schedView);
  if (!sc) return;
  const scheduleCall = async (action, body) => { await call("POST", "schedule/" + action, body); await reloadList(); };
  rows.append(h("div", { class: "scheds" },
    schedules.map((x) => h("button", { class: x.id === sc.id ? "on" : null, title: x.active ? "On show on the phone" : null, onclick: () => { S.schedView = x.id; renderList(); } },
      x.name + (x.active ? " ★" : "")))));
  rows.append(h("div", { class: "schedbar" },
    sc.active ? h("span", { class: "meta" }, "On show on the phone")
      : h("button", { onclick: () => scheduleCall("select", { id: sc.id }) }, "Show on the phone"),
    h("label", { class: "meta" }, h("input", { type: "checkbox", checked: S.list.automatic, onchange: (e) => scheduleCall("automatic", { on: e.target.checked }) }), "Switch by weekday"),
    h("span", { class: "spacer" }),
    h("button", { class: "link", onclick: () => { const n = prompt("New schedule's name"); if (n) scheduleCall("create", { name: n }); } }, "New"),
    h("button", { class: "link", onclick: () => { const n = prompt("Rename the schedule", sc.name); if (n) scheduleCall("rename", { id: sc.id, name: n }); } }, "Rename"),
    h("button", { class: "link", onclick: () => { const n = prompt("Name of the copy", sc.name + " copy"); if (n) scheduleCall("duplicate", { id: sc.id, name: n }); } }, "Copy"),
    schedules.length > 1 && h("button", { class: "link danger", onclick: () => { if (confirm("Delete the schedule " + sc.name + " and its blocks?")) { S.schedView = null; scheduleCall("delete", { id: sc.id }); } } }, "Delete")));
  if (S.list.automatic) {
    rows.append(h("div", { class: "days small" }, h("span", { class: "meta" }, "Used on"), DAYS.map((d, i) => h("button", {
      class: (sc.days & (1 << i)) ? "on" : null,
      onclick: () => scheduleCall("days", { id: sc.id, days: sc.days ^ (1 << i) }),
    }, d))));
  }
  const day = h("div", { class: "day", onclick: (e) => {
    if (e.target !== day) return;
    const m = Math.floor((e.offsetY / PX) / 15) * 15;
    newBlock(Math.min(m, 23 * 60), sc.id);
  } });
  day.style.height = 24 * 60 * PX + "px";
  for (let hr = 0; hr <= 24; hr++) {
    const line = h("div", { class: "hour" }, h("span", {}, String(hr).padStart(2, "0") + ":00"));
    line.style.top = hr * 60 * PX + "px";
    day.append(line);
  }
  if (sc.active) {
    const now = new Date();
    const line = h("div", { class: "now" });
    line.style.top = (now.getHours() * 60 + now.getMinutes()) * PX + "px";
    day.append(line);
  }
  const blocks = items.filter((b) => b.scheduleId === sc.id).sort((a, b) => a.start - b.start || a.end - b.end);
  // Blocks at the same time sit side by side.
  const placed = [];
  let cluster = [];
  let clusterEnd = -1;
  const flush = () => { const cols = Math.max(...cluster.map((x) => x.col)) + 1; cluster.forEach((x) => { x.cols = cols; }); cluster = []; };
  for (const b of blocks) {
    if (b.start >= clusterEnd && cluster.length) flush();
    const used = new Set(cluster.filter((x) => x.b.end > b.start).map((x) => x.col));
    let col = 0;
    while (used.has(col)) col++;
    const p = { b, col, cols: 1 };
    cluster.push(p);
    placed.push(p);
    clusterEnd = Math.max(clusterEnd, b.end);
  }
  if (cluster.length) flush();
  for (const p of placed) day.append(blockView(p));
  rows.append(day);
}

function blockView({ b, col, cols }) {
  const sel = S.sel && S.sel.type === "BLOCK" && S.sel.id === b.id;
  const time = h("div", { class: "tm" }, clock(b.start) + " – " + clock(b.end));
  const grip = h("div", { class: "grip", title: "Drag to change the end" });
  const el = h("div", { class: ["blk", sel && "sel", !matches(b) && "faded"].filter(Boolean).join(" "), title: b.title },
    h("div", { class: "t" }, b.title || "Untitled"), time,
    (b.tags || []).length > 0 && h("div", { class: "tm" }, b.tags.map((t) => "#" + t).join(" ")), grip);
  const place = (start, end) => {
    el.style.top = start * PX + "px";
    el.style.height = Math.max(14, (end - start) * PX - 2) + "px";
    time.textContent = clock(start) + " – " + clock(end);
  };
  place(b.start, b.end);
  el.style.left = "calc(52px + (100% - 56px) * " + col / cols + ")";
  el.style.width = "calc((100% - 56px) / " + cols + " - 3px)";
  el.addEventListener("pointerdown", (e) => {
    if (e.button !== 0) return;
    e.preventDefault();
    const resize = e.target === grip;
    const y0 = e.clientY;
    let start = b.start;
    let end = b.end;
    let moved = false;
    el.setPointerCapture(e.pointerId);
    const onMove = (ev) => {
      const d = Math.round((ev.clientY - y0) / PX / 5) * 5;
      if (Math.abs(ev.clientY - y0) > 3) moved = true;
      if (resize) { start = b.start; end = Math.min(24 * 60, Math.max(b.start + 5, b.end + d)); }
      else { const len = b.end - b.start; start = Math.min(24 * 60 - len, Math.max(0, b.start + d)); end = start + len; }
      place(start, end);
      el.classList.toggle("moving", moved);
    };
    const onUp = () => {
      el.removeEventListener("pointermove", onMove);
      el.removeEventListener("pointerup", onUp);
      el.classList.remove("moving");
      if (!moved) openItem("BLOCK", b.id);
      else if (start !== b.start || end !== b.end) setBlockTimes(b.id, start, end);
    };
    el.addEventListener("pointermove", onMove);
    el.addEventListener("pointerup", onUp);
  });
  return el;
}

/** Saves a block's new time from the timeline, keeping everything else about it (and any edit open in the editor). */
async function setBlockTimes(id, start, end) {
  try {
    const item = await api("GET", "item/BLOCK/" + id);
    await api("PUT", "item/BLOCK/" + id, { fields: Object.assign(item.fields, { startMinute: start, endMinute: end }) });
    if (S.sel && S.sel.type === "BLOCK" && S.sel.id === id) {
      if (dirty()) {
        S.form.startMinute = start;
        S.form.endMinute = end;
        renderEditor();
      } else await openItem("BLOCK", id, true);
    }
  } catch (e) { toast(e.message); }
  await reloadList();
}

async function newBlock(start, scheduleId) {
  if (!confirmLeave()) return;
  await openItem("BLOCK", 0, true);
  if (!S.form) return;
  S.form.startMinute = start;
  S.form.endMinute = Math.min(24 * 60, start + 60);
  S.form.scheduleId = String(scheduleId || S.schedView || S.form.scheduleId);
  S.clean = JSON.stringify(S.form);
  renderEditor();
  const title = document.querySelector(".editor input[type=text]");
  if (title) title.focus();
}

async function tick(type, id, checked, all) {
  try {
    const r = await api("POST", "item/" + type + "/" + id + "/check", { checked, all: !!all });
    if (r.open) {
      if (confirm("This plan has " + r.open + " open " + (r.open === 1 ? "subplan" : "subplans") + ". Complete it together with all of them?")) return tick(type, id, true, true);
    }
  } catch (e) { toast(e.message); }
  await reloadList();
}

// The editor.
function dirty() { return S.form != null && JSON.stringify(S.form) !== S.clean; }

function confirmLeave() {
  return !dirty() || confirm("Leave without saving your changes?");
}

async function openItem(type, id, quiet) {
  if (!quiet && !confirmLeave()) return;
  S.rv = null;
  try {
    if ((type === "PLAN" || type === "IDEA") && !S.lists[type]) S.lists[type] = await api("GET", "list/" + type);
    const item = await api("GET", "item/" + type + "/" + id);
    S.sel = { type, id };
    S.item = item;
    S.form = JSON.parse(JSON.stringify(item.fields));
    S.clean = JSON.stringify(S.form);
    S.stale = false;
    if (!quiet) S.linkTo = null;
    renderEditor();
    renderList();
  } catch (e) {
    if (e instanceof NeedsPairing) return showPairing();
    if (quiet) { closeEditor(); return; }
    toast(e.message);
  }
}

function closeEditor() {
  S.sel = S.item = S.form = S.clean = null;
  $(".editor").replaceChildren(h("p", { class: "empty" }, "Choose an item, or add one."));
  renderList();
}

function shown(field) {
  if (!field.showIf) return true;
  return Object.entries(field.showIf).every(([k, values]) => values.includes(S.form[k]));
}

function renderEditor() {
  const box = $(".editor");
  if (!box || !S.item) return;
  const { type, id } = S.sel;
  const t = tabOf(type);
  const fields = S.state.schema[type] || [];
  const form = h("div", {});
  const redraw = () => {
    if (type === "DECISION") form.replaceChildren(...decisionForm(redraw));
    else form.replaceChildren(...fields.filter(shown).map((f) => fieldView(f, redraw)));
  };
  redraw();
  const saveBtn = h("button", { class: "primary", onclick: save }, "Save");
  box.replaceChildren(...[
    h("div", { class: "head" },
      h("h2", {}, id === 0 ? "New " + t.singular.toLowerCase() : t.singular),
      h("button", { onclick: () => { if (confirmLeave()) closeEditor(); } }, "Close")),
    S.stale && h("div", { class: "banner warn" }, "This changed on the phone while you were editing.",
      h("button", { onclick: () => openItem(type, id, true) }, "Load the phone's version")),
    S.linkTo && id === 0 && h("div", { class: "banner" }, "It will be linked to " + S.linkToTitle + " when saved."),
    form,
    h("div", { class: "actions" }, saveBtn,
      type === "DECISION" && decisionActions(id),
      id !== 0 && h("button", { class: "danger", onclick: remove }, "Delete")),
    id !== 0 && extras(type, id)].filter(Boolean));
}

function fieldView(f, redraw) {
  const v = S.form[f.key];
  const set = (x) => { S.form[f.key] = x; };
  const label = h("label", {}, f.label + (f.required ? " *" : ""));
  switch (f.kind) {
    case "text":
      return h("div", { class: "field" }, label, h("input", { type: "text", value: v ?? "", oninput: (e) => set(e.target.value) }));
    case "multiline": {
      const ta = h("textarea", { rows: Math.min(14, Math.max(3, String(v ?? "").split("\n").length + 1)), oninput: (e) => set(e.target.value) });
      ta.value = v ?? "";
      return h("div", { class: "field" }, label, ta);
    }
    case "int":
      return h("div", { class: "field" }, label, h("input", { type: "number", value: v ?? "", oninput: (e) => set(e.target.value === "" ? null : parseInt(e.target.value, 10)) }));
    case "bool":
      return h("div", { class: "field check" }, h("label", {}, h("input", { type: "checkbox", checked: !!v, onchange: (e) => { set(e.target.checked); redraw(); } }), f.label));
    case "date":
      return h("div", { class: "field" }, label, h("div", { class: "inline" },
        h("input", { type: "date", value: v || "", onchange: (e) => set(e.target.value || null) }),
        v && h("button", { class: "link", onclick: () => { set(null); redraw(); } }, "Clear")));
    case "time":
      return h("div", { class: "field" }, label, h("input", {
        type: "time", value: v == null ? "" : timeValue(v),
        onchange: (e) => { const [hh, mm] = e.target.value.split(":").map(Number); set(e.target.value ? hh * 60 + mm : null); },
      }));
    case "enum":
      return h("div", { class: "field" }, label, h("select", { onchange: (e) => { set(e.target.value); redraw(); } },
        f.options.map((o) => h("option", { value: o.value, selected: String(v ?? "") === o.value }, o.label))));
    case "weekdays": {
      const names = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
      return h("div", { class: "field" }, label, h("div", { class: "days" }, names.map((n, i) => h("button", {
        class: (v & (1 << i)) ? "on" : null, type: "button",
        onclick: () => { set((v || 0) ^ (1 << i)); redraw(); },
      }, n))));
    }
    case "parent": {
      const own = S.sel.id;
      const items = (S.lists[S.sel.type] || { items: [] }).items;
      const below = new Set([own]);
      let grew = true;
      while (grew) { grew = false; for (const i of items) if (i.parentId && below.has(i.parentId) && !below.has(i.id)) { below.add(i.id); grew = true; } }
      const options = items.filter((i) => !below.has(i.id)).sort((a, b) => a.title.localeCompare(b.title));
      return h("div", { class: "field" }, label, h("select", { onchange: (e) => set(e.target.value ? Number(e.target.value) : null) },
        h("option", { value: "", selected: !v }, "None (top level)"),
        options.map((i) => h("option", { value: String(i.id), selected: v === i.id }, i.title))));
    }
    case "lines":
    case "checklist": {
      const checklist = f.kind === "checklist";
      const list = Array.isArray(v) ? v : [];
      const text = (x) => (checklist ? x.text : x);
      const box = h("div", { class: "lines" });
      list.forEach((x, i) => box.append(h("div", { class: "line" },
        checklist && h("input", { type: "checkbox", checked: x.done, onchange: (e) => { x.done = e.target.checked; } }),
        h("input", { type: "text", value: text(x), oninput: (e) => { if (checklist) x.text = e.target.value; else list[i] = e.target.value; } }),
        h("button", { class: "icon", title: "Up", disabled: i === 0, onclick: () => { [list[i - 1], list[i]] = [list[i], list[i - 1]]; redraw(); } }, "↑"),
        h("button", { class: "icon", title: "Down", disabled: i === list.length - 1, onclick: () => { [list[i + 1], list[i]] = [list[i], list[i + 1]]; redraw(); } }, "↓"),
        h("button", { class: "icon", title: "Remove", onclick: () => { list.splice(i, 1); redraw(); } }, "×"))));
      const add = h("input", {
        type: "text", placeholder: "Add a line and press Enter",
        onkeydown: (e) => {
          if (e.key !== "Enter" || !e.target.value.trim()) return;
          e.preventDefault();
          list.push(checklist ? { text: e.target.value.trim(), done: false } : e.target.value.trim());
          set(list);
          redraw();
          setTimeout(() => { const all = document.querySelectorAll(".lines input[placeholder]"); all.forEach((x) => { if (x.dataset.key === f.key) x.focus(); }); });
        },
      });
      add.dataset.key = f.key;
      box.append(h("div", { class: "line" }, add));
      return h("div", { class: "field" }, label, box);
    }
    default:
      return h("div", {});
  }
}

async function save() {
  const { type, id } = S.sel;
  try {
    const r = await api("PUT", "item/" + type + "/" + id, { fields: S.form, linkTo: id === 0 ? S.linkTo : undefined });
    if (r.warning) toast(r.warning); else toast("Saved");
    S.linkTo = null;
    S.clean = JSON.stringify(S.form);
    await reloadList();
    await openItem(type, r.id, true);
  } catch (e) {
    if (e instanceof NeedsPairing) return showPairing();
    toast(e.message);
  }
}

async function remove() {
  const { type, id } = S.sel;
  if (!confirm("Delete it? It goes to the recycle bin on the phone, where it can be put back.")) return;
  try {
    await api("DELETE", "item/" + type + "/" + id);
    S.form = null;
    closeEditor();
    await reloadList();
    toast("Moved to the recycle bin");
  } catch (e) { toast(e.message); }
}

// Below the form: tags, links, and a book's chapters or a plan's new task.
function extras(type, id) {
  const it = S.item;
  const wrap = h("div", {});
  const refresh = () => openItem(type, id, true);

  if (type === "PLAN") {
    wrap.append(h("div", { class: "section" }, h("h3", {}, "Tasks"),
      h("button", { onclick: () => newLinked("TASK", "PLAN:" + id, S.form.title) }, "+ Add task"),
      " ",
      h("button", { onclick: () => newChildPlan(id) }, "+ Add child plan")));
  }

  if (type === "BOOK") {
    const chapters = h("div", {});
    (it.chapters || []).forEach((c, i) => {
      const name = h("input", { type: "text", value: c.title });
      chapters.append(h("div", { class: "chapter" },
        h("input", { type: "checkbox", checked: c.internalized, title: "Done", onchange: async (e) => { await act("chapter/" + c.id + "/internalized", { internalized: e.target.checked }); refresh(); } }),
        name,
        h("span", { class: "count" }, "Read " + c.readCount + "×"),
        h("button", { class: "icon", title: "Read once more", onclick: async () => { await act("chapter/" + c.id + "/read", { delta: 1 }); refresh(); } }, "+1"),
        h("button", { class: "icon", title: "Rename", onclick: async () => { await act("chapter/" + c.id + "/rename", { title: name.value }); refresh(); } }, "✓"),
        h("button", { class: "icon", title: "Up", disabled: i === 0, onclick: async () => { await act("chapter/" + c.id + "/move", { offset: -1 }); refresh(); } }, "↑"),
        h("button", { class: "icon", title: "Down", disabled: i === it.chapters.length - 1, onclick: async () => { await act("chapter/" + c.id + "/move", { offset: 1 }); refresh(); } }, "↓"),
        h("button", { class: "icon", title: "Delete", onclick: async () => { if (confirm("Delete this chapter?")) { await act("chapter/" + c.id + "/delete", {}); refresh(); } } }, "×")));
    });
    const add = h("input", {
      type: "text", placeholder: "Add a chapter and press Enter",
      onkeydown: async (e) => {
        if (e.key !== "Enter" || !e.target.value.trim()) return;
        await act("item/BOOK/" + id + "/chapters", { title: e.target.value.trim() });
        refresh();
      },
    });
    wrap.append(h("div", { class: "section" }, h("h3", {}, "Chapters"), chapters, add));
  }

  const tags = h("div", {}, (it.tags || []).map((t) => h("span", { class: "chip" }, "#" + t.name,
    h("button", { class: "icon", title: "Remove", onclick: async () => { await call("DELETE", "item/" + type + "/" + id + "/tags/" + t.id); refresh(); } }, "×"))));
  const addTag = h("input", {
    type: "text", placeholder: "Add a tag and press Enter",
    onkeydown: async (e) => {
      if (e.key !== "Enter" || !e.target.value.trim()) return;
      await act("item/" + type + "/" + id + "/tags", { name: e.target.value.trim() });
      refresh();
    },
  });
  wrap.append(h("div", { class: "section" }, h("h3", {}, "Tags"), tags, h("div", { class: "picker" }, addTag)));

  const links = h("div", { class: "links" }, (it.links || []).map((l) => h("div", { class: "link" },
    h("span", { class: "kind" }, l.typeLabel),
    h("a", { onclick: () => openLinked(l.type, l.id) }, l.title || "Untitled"),
    l.label && h("span", { class: "label" }, l.label),
    h("button", { class: "icon", title: "Unlink", onclick: async () => { await call("DELETE", "item/" + type + "/" + id + "/links/" + l.type + "/" + l.id); refresh(); } }, "×"))));
  wrap.append(h("div", { class: "section" }, h("h3", {}, "Linked items"), links, linkPicker(type, id, refresh)));
  if (it.images) wrap.append(imagesSection(type, id, it.images, refresh));
  if (it.revision) wrap.append(revisionSection(type, id, it.revision, refresh));
  return wrap;
}

function linkPicker(type, id, refresh) {
  const hits = h("div", { class: "hits", hidden: true });
  let timer = null;
  const input = h("input", {
    type: "text", placeholder: "Link to… (type to search every tab)",
    oninput: (e) => {
      clearTimeout(timer);
      const q = e.target.value.trim();
      if (!q) { hits.hidden = true; return; }
      timer = setTimeout(async () => {
        const r = await api("GET", "search?q=" + encodeURIComponent(q)).catch(() => ({ items: [] }));
        const linked = new Set((S.item.links || []).map((l) => l.type + ":" + l.id));
        const found = r.items.filter((x) => !(x.type === type && x.id === id) && !linked.has(x.type + ":" + x.id));
        hits.replaceChildren(...found.map((x) => h("div", {
          class: "hit",
          onclick: async () => { hits.hidden = true; input.value = ""; await act("item/" + type + "/" + id + "/links", { type: x.type, id: x.id }); refresh(); },
        }, h("span", { class: "kind" }, x.typeLabel), x.title || "Untitled", x.subtitle ? " — " + x.subtitle : "")));
        hits.hidden = found.length === 0;
      }, 200);
    },
    onblur: () => setTimeout(() => { hits.hidden = true; }, 200),
  });
  return h("div", { class: "picker" }, input, hits);
}

async function call(method, path, body) {
  try { return await api(method, path, body); } catch (e) { toast(e.message); return null; }
}
const act = (path, body) => call("POST", path, body);

async function openLinked(type, id) {
  if (!confirmLeave()) return;
  if (S.state.tabs.some((t) => t.type === type) && type !== S.tab) {
    S.form = null;
    await openTab(type);
  }
  if (type === "CHAPTER") { toast("Chapters are edited on their book's page."); return; }
  await openItem(type, id, true);
}

async function newLinked(type, linkTo, title) {
  if (!confirmLeave()) return;
  S.form = null;
  if (type !== S.tab) await openTab(type);
  await openItem(type, 0, true);
  S.linkTo = linkTo;
  S.linkToTitle = "“" + (title || "the plan") + "”";
  renderEditor();
}

async function newChildIdea(parentId) {
  if (!confirmLeave()) return;
  await openItem("IDEA", 0, true);
  S.form.parentId = parentId;
  S.clean = JSON.stringify(S.form);
  renderEditor();
}

async function newChildPlan(parentId) {
  if (!confirmLeave()) return;
  await openItem("PLAN", 0, true);
  S.form.parentId = parentId;
  S.clean = JSON.stringify(S.form);
  renderEditor();
}

start();

// Images of people, ideas and notes (§2.100), from the images folder on the phone.
const imageUrl = (name, size) => "/api/image/" + encodeURIComponent(name) + "?size=" + size;

function imagesSection(type, id, images, refresh) {
  const upload = async (files) => {
    const pictures = files.filter((f) => f.type.startsWith("image/"));
    if (!pictures.length) return toast("Only pictures can be added.");
    for (const f of pictures) {
      try { await api("POST", "item/" + type + "/" + id + "/images", f); } catch (e) { toast(e.message); break; }
    }
    refresh();
  };
  const grid = h("div", { class: "imgs" }, images.list.map((im) => {
    const img = h("img", { src: imageUrl(im.name, 300), alt: "", loading: "lazy", onclick: () => lightbox(images.list, images.list.indexOf(im)) });
    img.addEventListener("error", () => img.replaceWith(h("div", { class: "missing" }, "Not in the images folder")));
    return h("div", { class: "img" }, img, h("button", {
      class: "x", title: "Move to the recycle bin",
      onclick: async () => { if (confirm("Move this picture to the recycle bin?")) { await call("DELETE", "item/" + type + "/" + id + "/images/" + im.id); refresh(); } },
    }, "×"));
  }));
  const file = h("input", { type: "file", accept: "image/*", multiple: true, hidden: true, onchange: (e) => upload([...e.target.files]) });
  const drop = h("div", {
    class: "dropzone",
    ondragover: (e) => { if (e.dataTransfer.types.includes("Files")) { e.preventDefault(); drop.classList.add("over"); } },
    ondragleave: () => drop.classList.remove("over"),
    ondrop: (e) => { e.preventDefault(); drop.classList.remove("over"); upload([...e.dataTransfer.files]); },
  }, "Drop pictures here, paste one (Ctrl+V), or ", h("button", { class: "link", onclick: () => file.click() }, "choose files"), file);
  S.pasteImages = upload;
  return h("div", { class: "section" }, h("h3", {}, "Images"),
    !images.folder && h("p", { class: "meta" }, "Choose the images folder on the phone first: Settings › Data › Images folder."),
    grid, images.folder && drop);
}

document.addEventListener("paste", (e) => {
  const typing = /INPUT|TEXTAREA/.test(document.activeElement?.tagName || "");
  const files = [...(e.clipboardData?.files || [])];
  if (typing || !files.length || !S.item || !S.item.images || !S.pasteImages) return;
  e.preventDefault();
  S.pasteImages(files);
});

function lightbox(list, at) {
  let i = at;
  const img = h("img", { alt: "" });
  const show = () => { img.src = imageUrl(list[i].name, 1600); };
  const close = () => { box.remove(); document.removeEventListener("keydown", keys, true); };
  const keys = (e) => {
    if (e.key === "Escape") close();
    else if (e.key === "ArrowRight" && i < list.length - 1) { i++; show(); }
    else if (e.key === "ArrowLeft" && i > 0) { i--; show(); }
    else return;
    e.preventDefault(); e.stopPropagation();
  };
  const box = h("div", { class: "lightbox", onclick: close }, img);
  document.addEventListener("keydown", keys, true);
  show();
  document.body.append(box);
}

// Revising (§2.86): an idea (with the ideas under it, or alone) or a note is a set; each item in a set has a card.
function revisionSection(type, id, r, refresh) {
  const below = h("input", { type: "checkbox", checked: true });
  const change = async (on) => { await act("item/" + type + "/" + id + "/revision", { on, below: below.checked }); refresh(); };
  return h("div", { class: "section" }, h("h3", {}, "Revising"),
    r.set
      ? h("div", { class: "inline" }, h("span", {}, type === "IDEA" && r.below ? "In revision, with the ideas under it." : "In revision."),
        h("button", { onclick: () => openTab("REVISE") }, "Open Revise"),
        h("button", { class: "danger", onclick: () => { if (confirm("Remove it from revision? Its progress is forgotten.")) change(false); } }, "Remove from revision"))
      : h("div", { class: "inline" }, h("button", { onclick: () => change(true) }, "Add to revision"),
        type === "IDEA" && r.countBelow > 1 && h("label", { class: "meta" }, below, "with the " + (r.countBelow - 1) + " ideas under it")));
}

function renderReviseList(box) {
  const d = S.list;
  const t = d.today;
  const perDay = h("select", { onchange: async (e) => { await act("revise/perday", { n: Number(e.target.value) }); reloadList(); } },
    [3, 5, 10, 20, 50].map((n) => h("option", { value: String(n), selected: n === d.perDay }, n + " new a day")));
  const sets = d.sets.filter((x) => !S.query || x.title.toLowerCase().includes(S.query.toLowerCase()));
  const rows = h("div", { class: "rows" },
    h("div", { class: "today" },
      h("div", { class: "title" }, "Today"),
      h("div", { class: "meta" }, t.due + " due · " + t.new + " new · " + t.reviewed + " reviewed today" + (t.streak ? " · " + t.streak + "-day streak" : "")),
      h("div", { class: "inline" }, h("button", { class: "primary", disabled: t.due + t.new === 0, onclick: () => startReview(null) }, t.due + t.new ? "Start review" : "All done for today"), perDay)),
    sets.length ? sets.map((x) => h("div", {
      class: "row" + (S.rv && S.rv.setId === x.id ? " sel" : ""), onclick: () => startRead(x.id),
    },
    h("div", { class: "ring", title: Math.round(x.revised * 100) + "% revised" }, Math.round(x.revised * 100) + "%"),
    h("div", { class: "body" },
      h("div", { class: "title" }, x.title || "Untitled"),
      h("div", { class: "meta" }, [x.kind || (x.type === "NOTE" ? "Note" : "Idea"), x.count + (x.count === 1 ? " item" : " items"), x.due ? x.due + " due" : null, x.new ? x.new + " new" : null,
        x.lastReviewed ? "last " + new Date(x.lastReviewed).toLocaleDateString() : "not revised yet"].filter(Boolean).join(" · "))),
    h("div", { class: "acts" }, x.due + x.new > 0 && h("button", { class: "icon", title: "Review what is due in this set", onclick: (e) => { e.stopPropagation(); startReview(x.id); } }, "Review"))))
      : h("p", { class: "empty" }, S.query ? "No set matches." : "Nothing is being revised yet. Open an idea or a note and choose Add to revision."));
  const top = box.dataset.tab === "REVISE" ? box.scrollTop : 0;
  box.replaceChildren(h("div", { class: "bar" }, h("h2", {}, "Revise")), rows);
  box.scrollTop = top;
  box.dataset.tab = "REVISE";
}

async function startReview(setId) {
  if (!confirmLeave()) return;
  try {
    const q = await api("GET", "revise/queue" + (setId ? "?set=" + setId : ""));
    S.sel = S.item = S.form = S.clean = null;
    S.rv = { mode: "review", setId, cards: q.cards, i: 0, shown: false, done: 0 };
    renderReader();
  } catch (e) { toast(e.message); }
}

async function startRead(setId, key) {
  if (!confirmLeave()) return;
  try {
    const tree = await api("GET", "revise/set/" + setId);
    S.sel = S.item = S.form = S.clean = null;
    S.rv = { mode: "read", setId, tree, key: key || tree.root, history: [] };
    renderReader();
    renderList();
  } catch (e) { toast(e.message); }
}

function itemText(n) {
  return [
    n.body && h("p", { class: "rv-body" }, n.body),
    (n.list || []).length > 0 && h("ul", {}, n.list.map((x) => h("li", {}, x))),
  ];
}

function renderReader() {
  const box = $(".editor");
  const rv = S.rv;
  if (!box || !rv) return;
  if (rv.mode === "review") {
    const card = rv.cards[rv.i];
    if (!card) {
      box.replaceChildren(h("div", { class: "reader" }, h("h2", {}, "Done"),
        h("p", {}, rv.done ? "You reviewed " + rv.done + (rv.done === 1 ? " card." : " cards.") + " Nothing more is due now." : "Nothing is due now."),
        h("button", { onclick: () => { S.rv = null; closeEditor(); reloadList(); } }, "Close")));
      return;
    }
    const rate = async (rating) => {
      try { await api("POST", "revise/rate", { type: card.type, id: card.id, rating }); } catch (e) { return toast(e.message); }
      rv.done++;
      // Again comes back at the end of this review.
      if (rating === "AGAIN") rv.cards.push(card);
      rv.i++;
      rv.shown = false;
      renderReader();
      reloadList();
    };
    box.replaceChildren(h("div", { class: "reader" },
      h("div", { class: "head" }, h("h2", {}, "Review · " + (rv.i + 1) + " of " + rv.cards.length), h("button", { onclick: () => { S.rv = null; closeEditor(); } }, "Stop")),
      card.path.length > 0 && h("div", { class: "crumbs" }, card.path.join(" › ")),
      h("div", { class: "kind" }, (card.kind || (card.type === "NOTE" ? "Note" : "")) + (card.new ? " · new" : "")),
      h("div", { class: "rv-title" }, card.title || "Untitled"),
      rv.shown
        ? h("div", {}, itemText(card),
          card.children.length > 0 && h("div", { class: "under" }, h("div", { class: "meta" }, "Under it"), h("ul", {}, card.children.map((x) => h("li", {}, x)))),
          h("div", { class: "ratings" }, ["AGAIN", "HARD", "GOOD", "EASY"].map((r, i) => h("button", { class: r === "GOOD" ? "primary" : null, onclick: () => rate(r), title: "Key " + (i + 1) },
            h("div", {}, r[0] + r.slice(1).toLowerCase()), h("div", { class: "meta" }, card.preview[r] || "")))))
        : h("button", { class: "primary show", onclick: () => { rv.shown = true; renderReader(); }, title: "Space" }, "Show answer")));
    rv.rate = rate;
    return;
  }
  // Read: one place of the set at a time, as on the phone.
  const tree = rv.tree;
  const n = tree.nodes[rv.key];
  if (!n) { rv.key = tree.root; return renderReader(); }
  const go = (key) => { rv.history.push(rv.key); rv.key = key; renderReader(); };
  const path = [];
  for (let k = n.parent; k; k = tree.nodes[k].parent) path.unshift(tree.nodes[k]);
  const at = tree.order.indexOf(rv.key);
  const mark = (x) => (x.revised ? " ✓" : x.due ? " ●" : "");
  rv.prev = at > 0 ? () => go(tree.order[at - 1]) : null;
  rv.next = at < tree.order.length - 1 ? () => go(tree.order[at + 1]) : null;
  box.replaceChildren(h("div", { class: "reader" },
    h("div", { class: "head" }, h("h2", {}, "Read"),
      rv.history.length > 0 && h("button", { onclick: () => { rv.key = rv.history.pop(); renderReader(); } }, "Back"),
      n.type && n.id && h("button", { onclick: () => openLinked(n.type, n.id) }, "Open to edit"),
      h("button", { onclick: () => { S.rv = null; closeEditor(); } }, "Close")),
    path.length > 0 && h("div", { class: "crumbs" }, path.map((p, i) => [i > 0 && " › ", h("a", { onclick: () => go(p.key) }, p.title)])),
    h("div", { class: "kind" }, n.kind || (n.type === "NOTE" ? "Note" : "")),
    h("div", { class: "rv-title" }, (n.title || "Untitled") + mark(n)),
    itemText(n),
    n.children.length > 0 && h("div", { class: "under" }, h("div", { class: "meta" }, "Under it"),
      h("ul", {}, n.children.map((k) => h("li", {}, h("a", { onclick: () => go(k) }, tree.nodes[k].title || "Untitled"), mark(tree.nodes[k]))))),
    h("div", { class: "actions" },
      h("button", { disabled: !rv.prev, onclick: () => rv.prev && rv.prev(), title: "←" }, "← Previous"),
      h("button", { class: "primary", disabled: !rv.next, onclick: () => rv.next && rv.next(), title: "→" }, "Next →"),
      h("span", { class: "meta" }, (at + 1) + " of " + tree.order.length))));
}

/** Keys while revising: Space shows the answer, 1 to 4 rate; ← and → step through what is read. */
function readerKey(e) {
  const rv = S.rv;
  if (rv.mode === "review") {
    const card = rv.cards[rv.i];
    if (!card) return false;
    if (e.key === " " && !rv.shown) { rv.shown = true; renderReader(); return true; }
    if (rv.shown && "1234".includes(e.key) && e.key.length === 1) { rv.rate(["AGAIN", "HARD", "GOOD", "EASY"][Number(e.key) - 1]); return true; }
    return false;
  }
  if (e.key === "ArrowRight" && rv.next) { rv.next(); return true; }
  if (e.key === "ArrowLeft" && rv.prev) { rv.prev(); return true; }
  return false;
}

// Decisions (§2.107), as on the phone's page (§2.105): open, everything can be changed; once decided,
// what was written is kept, and only the review date, the review, notes and priority change.
const DECISION_CHIPS = [["CURRENT", "Current"], ["OPEN", "Open"], ["TO_REVIEW", "To review"], ["HISTORY", "History"], ["ALL", "All"]];

function decisionShown(i) {
  switch (S.decShown) {
    case "OPEN": return i.status === "OPEN";
    case "TO_REVIEW": return !!i.reviewDue;
    case "HISTORY": return i.status === "REVIEWED" || i.status === "SUPERSEDED";
    case "ALL": return true;
    default: return i.status === "OPEN" || i.status === "DECIDED";
  }
}

function decisionChips(items) {
  const count = { OPEN: items.filter((i) => i.status === "OPEN").length, TO_REVIEW: items.filter((i) => i.reviewDue).length };
  return h("div", { class: "days small" }, DECISION_CHIPS.map(([v, label]) => h("button", {
    class: S.decShown === v ? "on" : null, type: "button",
    onclick: () => { S.decShown = v; keep("decShown", v); renderList(); },
  }, label + (count[v] ? " (" + count[v] + ")" : ""))));
}

const frozen = (f) => f.status !== "OPEN";
const when = (ms) => ms ? new Date(ms).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" }) : "";

function decisionTotals(f) {
  const w = f.criteria.map((c) => c.weight);
  const most = w.reduce((a, b) => a + b, 0) * S.state.decision.max;
  return f.options.map((o, oi) => {
    if (!w.length || !w.some((_, ci) => f.scores[oi + ":" + ci] != null)) return null;
    return w.reduce((a, wt, ci) => a + wt * (f.scores[oi + ":" + ci] || 0), 0) / most;
  });
}

function bestOf(totals) {
  const top = Math.max(...totals.filter((t) => t != null));
  const at = totals.map((t, i) => (t === top ? i : -1)).filter((i) => i >= 0);
  return at.length === 1 ? at[0] : null;
}

// Scores are kept by option and criterion position, so taking one out moves the ones after it up.
function dropScores(f, kind, at) {
  const next = {};
  for (const [k, v] of Object.entries(f.scores)) {
    let [o, c] = k.split(":").map(Number);
    if (kind === "o") { if (o === at) continue; if (o > at) o--; } else { if (c === at) continue; if (c > at) c--; }
    next[o + ":" + c] = v;
  }
  f.scores = next;
}

function textField(f, key, label, rows, hint) {
  const ta = h("textarea", { rows: rows || 3, placeholder: hint || null, oninput: (e) => { f[key] = e.target.value; } });
  ta.value = f[key] || "";
  return h("div", { class: "field" }, h("label", {}, label), ta);
}

function readOnly(label, text) {
  return text && h("div", { class: "field" }, h("label", {}, label), h("div", { class: "kept" }, text));
}

function scale(value, onPick, min, max) {
  const out = [];
  for (let n = min; n <= max; n++) out.push(h("button", { type: "button", class: value === n ? "on" : null, onclick: () => onPick(n) }, String(n)));
  return h("div", { class: "days small" }, out);
}

function decisionForm(redraw) {
  const f = S.form;
  const id = S.sel.id;
  const out = [];
  const history = [
    f.revisits && h("div", { class: "meta" }, "Revisits ", h("a", { onclick: () => openItem("DECISION", f.revisits.id) }, f.revisits.question)),
    ...(f.revisitedBy || []).map((r) => h("div", { class: "meta" }, r.status === "OPEN" ? "Being revisited in " : "Superseded by ",
      h("a", { onclick: () => openItem("DECISION", r.id) }, r.question))),
  ].filter(Boolean);
  const priority = (S.state.schema.TASK || []).find((x) => x.key === "priority");

  if (!frozen(f)) {
    out.push(h("div", { class: "field" }, h("label", {}, "What are you deciding? *"),
      h("input", { type: "text", value: f.question, oninput: (e) => { f.question = e.target.value; } })));
    out.push(...history);
    out.push(textField(f, "context", "Context: what led to this, what you know"));
    out.push(h("div", { class: "field check" }, h("label", {},
      h("input", { type: "checkbox", checked: f.reversible, onchange: (e) => { f.reversible = e.target.checked; redraw(); } }), "Easy to undo"),
      h("div", { class: "meta" }, f.reversible ? "A two-way door: decide quickly, you can go back." : "A one-way door: hard to undo, so take your time.")));

    const totals = decisionTotals(f);
    const best = bestOf(totals);
    const weighing = f.criteria.length > 0;
    const opts = h("div", {});
    f.options.forEach((o, oi) => {
      const chosen = f.chosen === oi;
      opts.append(h("div", { class: "option" + (chosen ? " chosen" : "") },
        h("div", { class: "inline" },
          h("input", { type: "text", placeholder: "Option " + (oi + 1), value: o.title, oninput: (e) => { o.title = e.target.value; } }),
          h("button", { type: "button", class: chosen ? "primary" : null, onclick: () => { f.chosen = chosen ? -1 : oi; redraw(); } }, chosen ? "Chosen ✓" : "Choose"),
          h("button", { class: "icon", title: "Remove", onclick: () => {
            f.options.splice(oi, 1); dropScores(f, "o", oi);
            if (f.chosen === oi) f.chosen = -1; else if (f.chosen > oi) f.chosen--;
            redraw();
          } }, "×")),
        h("div", { class: "proscons" }, textField(o, "pros", "For", 2), textField(o, "cons", "Against", 2)),
        weighing && f.criteria.map((c, ci) => h("div", { class: "inline score" },
          h("span", { class: "meta" }, (c.title || "Criterion " + (ci + 1)) + " ×" + c.weight),
          scale(f.scores[oi + ":" + ci], (n) => { const k = oi + ":" + ci; if (f.scores[k] === n) delete f.scores[k]; else f.scores[k] = n; redraw(); },
            S.state.decision.min, S.state.decision.max))),
        totals[oi] != null && h("div", { class: "meta" }, "Score " + Math.round(totals[oi] * 100) + "%" + (best === oi ? " · highest" : ""))));
    });
    out.push(h("div", { class: "section" }, h("h3", {}, "Options"), opts,
      h("div", { class: "inline" },
        h("button", { onclick: () => { f.options.push({ title: "", pros: "", cons: "" }); redraw(); } }, "+ Option"),
        !weighing && h("button", { onclick: () => { f.criteria.push({ title: "", weight: 3 }); redraw(); } }, "Weigh on criteria")),
      f.options.length === 2 && h("p", { class: "meta" }, "Only two options? Is there a third, or a way to do both?")));

    if (weighing) {
      out.push(h("div", { class: "section" }, h("h3", {}, "Criteria and how much each matters"),
        f.criteria.map((c, ci) => h("div", { class: "inline crit" },
          h("input", { type: "text", placeholder: "Criterion " + (ci + 1), value: c.title, oninput: (e) => { c.title = e.target.value; } }),
          scale(c.weight, (n) => { c.weight = n; redraw(); }, S.state.decision.min, S.state.decision.max),
          h("button", { class: "icon", title: "Remove", onclick: () => { f.criteria.splice(ci, 1); dropScores(f, "c", ci); redraw(); } }, "×"))),
        h("button", { onclick: () => { f.criteria.push({ title: "", weight: 3 }); redraw(); } }, "+ Criterion")));
    }

    const prompts = S.state.decision.prompts.slice(0, f.reversible ? 2 : undefined);
    out.push(h("div", { class: "section" }, h("h3", {}, "Think it through"), h("ul", { class: "prompts" }, prompts.map((p) => h("li", {}, p)))));

    out.push(h("div", { class: "section" }, h("h3", {}, "The choice"),
      textField(f, "reasons", "Why this option"),
      textField(f, "expected", "What you expect to happen"),
      h("div", { class: "field" }, h("label", {}, "How sure are you? " + (f.confidence == null ? "(not set)" : f.confidence + "%")),
        h("div", { class: "inline" },
          h("input", { type: "range", min: 0, max: 100, step: 5, value: f.confidence ?? 50, onchange: (e) => { f.confidence = Number(e.target.value); redraw(); } }),
          f.confidence != null && h("button", { class: "link", onclick: () => { f.confidence = null; redraw(); } }, "Clear"))),
      textField(f, "premortem", "Pre-mortem: it's a year from now and this went badly. Why?"),
      h("div", { class: "field" }, h("label", {}, "Review on"), h("div", { class: "inline" },
        h("input", { type: "date", value: f.reviewOn || "", onchange: (e) => { f.reviewOn = e.target.value || null; } })))));
  } else {
    const chosen = f.options[f.chosen];
    out.push(h("h3", { class: "question" }, f.question));
    out.push(...history);
    out.push(h("div", { class: "banner" }, h("div", {},
      h("div", {}, "Decided on " + when(f.decidedAt) + (f.status === "SUPERSEDED" ? " · superseded" : f.status === "REVIEWED" ? " · reviewed " + when(f.reviewedAt) : "")),
      chosen && h("strong", {}, chosen.title),
      h("div", { class: "meta" }, (f.reversible ? "Easy to undo" : "Hard to undo") + (f.confidence != null ? " · " + f.confidence + "% sure" : "")))));
    out.push(readOnly("Context", f.context), readOnly("Why", f.reasons), readOnly("Expected", f.expected), readOnly("Pre-mortem", f.premortem));
    const totals = decisionTotals(f);
    out.push(h("div", { class: "field" }, h("label", {}, "Options weighed"), h("ul", { class: "prompts" }, f.options.map((o, oi) => h("li", {},
      (oi === f.chosen ? "✓ " : "") + o.title + (totals[oi] != null ? " · " + Math.round(totals[oi] * 100) + "%" : ""),
      (o.pros || o.cons) && h("div", { class: "meta" }, [o.pros && "For: " + o.pros, o.cons && "Against: " + o.cons].filter(Boolean).join(" · ")))))));
    if (f.criteria.length) out.push(readOnly("Weighed on", f.criteria.map((c) => c.title + " ×" + c.weight).join(", ")));
    if (f.status === "DECIDED") {
      out.push(h("div", { class: "field" }, h("label", {}, "Review on (a reminder at 9:00 that day)"), h("div", { class: "inline" },
        h("input", { type: "date", value: f.reviewOn || "", onchange: (e) => { f.reviewOn = e.target.value || null; } }))));
    }
    out.push(h("div", { class: "section" }, h("h3", {}, "Review"),
      textField(f, "outcome", "What happened"),
      h("div", { class: "field" }, h("label", {}, "Looking back, given what you knew then"),
        h("div", { class: "days small" }, S.state.decision.verdicts.filter((v) => v.value !== "NONE").map((v) => h("button", {
          type: "button", class: f.verdict === v.value ? "on" : null,
          onclick: () => { f.verdict = f.verdict === v.value ? "NONE" : v.value; redraw(); },
        }, v.label)))),
      textField(f, "lessons", "Lessons")));
    const add = h("input", {
      type: "text", placeholder: "Add a note and press Enter",
      onkeydown: async (e) => {
        if (e.key !== "Enter" || !e.target.value.trim()) return;
        if (await act("item/DECISION/" + id + "/notes", { text: e.target.value.trim() })) openItem("DECISION", id, true);
      },
    });
    out.push(h("div", { class: "section" }, h("h3", {}, "Notes since"),
      (f.notes || []).map((n) => h("div", { class: "line inline" }, h("span", { class: "meta" }, when(n.at)), h("span", {}, n.text),
        h("button", { class: "icon", title: "Delete", onclick: async () => { if (confirm("Delete this note?") && await call("DELETE", "item/DECISION/" + id + "/notes/" + n.id)) openItem("DECISION", id, true); } }, "×"))),
      h("div", { class: "picker" }, add)));
  }
  if (priority) out.push(fieldView(priority, redraw));
  return out.filter(Boolean);
}

/** Decide, Mark as reviewed, + Task to act on it and Revisit, next to Save. */
function decisionActions(id) {
  const f = S.form;
  // A button that saves the form first, as Decide and Mark as reviewed act on what was written.
  const after = (label, path, ask) => h("button", {
    onclick: async () => {
      if (ask && !confirm(ask)) return;
      try {
        const saved = await api("PUT", "item/DECISION/" + id, { fields: f });
        await api("POST", "item/DECISION/" + saved.id + "/" + path, {});
        S.form = null;
        await reloadList();
        await openItem("DECISION", saved.id, true);
        toast(path === "decide" ? "Decided. It's kept as it is now; add notes or review it later." : "Reviewed");
      } catch (e) { toast(e.message); }
    },
  }, label);
  if (!frozen(f)) {
    return after("Decide", "decide", "Decide now? What you wrote is kept as it is from now on; to change your mind later, revisit it.");
  }
  return [
    f.status === "DECIDED" && after("Mark as reviewed", "reviewed"),
    id !== 0 && h("button", { onclick: () => newLinked("TASK", "DECISION:" + id, f.question) }, "+ Task to act on it"),
    h("button", {
      onclick: async () => {
        if (!confirmLeave()) return;
        const r = await act("item/DECISION/" + id + "/revisit", {});
        if (r) { S.form = null; await reloadList(); await openItem("DECISION", r.id, true); toast("A new decision to decide again; the old one stays as it was."); }
      },
    }, "Revisit"),
  ].filter(Boolean);
}
