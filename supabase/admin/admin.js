"use strict";

const $ = id => document.getElementById(id);
const login = $("login"), workspace = $("workspace"), users = $("users"), search = $("search");
const labels = { active: "이용 중", expired: "만료", paused: "정지" };
const actions = { extend: "기간 연장", pause: "이용 정지", resume: "이용 재개", alias: "별명 변경", transfer: "기기 변경" };
const day = 86_400_000;
const date = new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short" });
let origin, token, offset = 0, listRequest = 0;
const pendingChanges = new Map();
login.elements.origin.value = localStorage.getItem("licenseProjectOrigin") || "";

function notice(text) { $("message").textContent = text; }
function element(tag, text, className) {
  const node = document.createElement(tag);
  node.textContent = text;
  if (className) node.className = className;
  return node;
}
async function call(path, body) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers.Authorization = "Bearer " + token;
  const response = await fetch(origin + "/functions/v1/delivery-license/" + path, {
    method: "POST", headers, body: JSON.stringify(body), redirect: "error",
  });
  const json = await response.json();
  if (response.status === 403 && token) signOut();
  if (!response.ok) throw new Error(json.message || "서버 응답을 확인해 주세요.");
  return json;
}

function signOut() {
  ++listRequest;
  token = null;
  login.reset();
  login.elements.origin.value = origin || "";
  search.reset();
  login.hidden = false;
  workspace.hidden = true;
  $("logout").hidden = true;
  users.replaceChildren();
  notice("");
}

async function run(button, operation) {
  if (button.disabled) return;
  button.disabled = true;
  try { await operation(); }
  catch (error) { notice(error instanceof TypeError ? "서버에 연결하지 못했어요." : error.message); }
    finally {
      button.disabled = button.id === "previous" ? offset === 0
        : button.id === "next" ? users.dataset.more !== "true" : false;
    }
}

login.addEventListener("submit", event => {
  event.preventDefault();
  run(event.submitter, async () => {
    const url = new URL(login.elements.origin.value);
    if (url.protocol !== "https:" || !url.hostname.endsWith(".supabase.co") || url.pathname !== "/"
        || url.search || url.hash || url.username || url.password || url.port) throw new Error("Supabase 프로젝트 HTTPS 주소를 입력해 주세요.");
    origin = url.origin;
    const result = await call("login", { email: login.elements.email.value, password: login.elements.password.value });
    login.elements.password.value = "";
    token = result.token;
    localStorage.setItem("licenseProjectOrigin", origin);
    login.hidden = true;
    workspace.hidden = false;
    $("logout").hidden = false;
    offset = 0;
    notice("");
    await load();
  });
});
$("logout").addEventListener("click", signOut);
search.addEventListener("submit", event => {
  event.preventDefault();
  offset = 0;
  run(event.submitter, load);
});
$("previous").addEventListener("click", event => {
  offset = Math.max(0, offset - 30);
  run(event.currentTarget, load);
});
$("next").addEventListener("click", event => {
  offset += 30;
  run(event.currentTarget, load);
});

async function load() {
  const sequence = ++listRequest;
  const data = await call("overview", { query: search.elements.query.value, offset });
  if (sequence !== listRequest) return;
  $("stats").replaceChildren(...[["전체 사용자", data.total], ["이용 중", data.active], ["만료", data.expired], ["정지", data.paused]].map(([label, count]) => {
    const stat = element("div", label, "stat");
    stat.append(element("strong", count + "명"));
    return stat;
  }));
  users.replaceChildren(...data.rows.map(card));
  if (!data.rows.length) users.append(element("p", "검색 결과가 없습니다."));
  $("previous").disabled = offset === 0;
  $("next").disabled = data.rows.length < 30;
  users.dataset.more = String(data.rows.length === 30);
}

function card(account) {
  const node = $("member").content.cloneNode(true);
  const get = id => node.querySelector("[data-" + id + "]");
  get("alias").textContent = account.alias;
  get("account").textContent = "사용자 번호 " + account.label_id;
  get("state").textContent = labels[account.state];
  get("state").classList.add(account.state);
  const expiry = Date.parse(account.expires_at);
  get("remaining").textContent = Math.max(0, Math.ceil((expiry - Date.now()) / day)) + "일";
  get("expiry").textContent = date.format(expiry);
  // Apps up to 1.4.2 authenticate without reporting a version.
  get("app").textContent = !account.last_auth_at ? "기록 없음"
    : /^\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(account.last_app_version ?? "") ? account.last_app_version : "1.4.2 이하";
  const choices = [...node.querySelectorAll("input[type=radio]")];
  choices.forEach(input => input.name = "duration-" + account.id);
  const estimate = get("estimate"), extend = get("extend"), pause = get("pause");
  const duration = () => choices.find(input => input.checked).value;
  const update = () => {
    estimate.textContent = Math.max(0, Math.ceil((expiry - Date.now()) / day)) + Number(duration()) + "일";
    extend.textContent = duration() + "일 연장하기";
  };
  choices.forEach(input => input.addEventListener("change", update));
  update();
  extend.addEventListener("click", () => run(extend, () => save(account.id, "extend", duration())));
  pause.textContent = account.paused ? "이용 재개" : "이용 정지";
  pause.addEventListener("click", () => run(pause, () => save(account.id, account.paused ? "resume" : "pause", "")));
  get("alias-edit").addEventListener("click", event => edit(event.currentTarget, account, "alias", "새 별명", account.alias));
  get("transfer").addEventListener("click", event => edit(event.currentTarget, account, "transfer", "새 기기의 등록번호 (16자리)", ""));
  const history = get("history"), events = get("events");
  history.addEventListener("click", () => run(history, async () => {
    if (!events.hidden) { events.hidden = true; return; }
    const rows = await call("history", { id: account.id });
    events.replaceChildren(...rows.map(row => element("li", actions[row.action]
      + (row.days ? " +" + row.days + "일" : "") + " · " + date.format(Date.parse(row.recorded_at)))));
    if (!rows.length) events.append(element("li", "변경 이력이 없어요."));
    events.hidden = false;
  }));
  return node;
}

function edit(button, account, action, label, value) {
  const dialog = $("edit"), input = $("edit-value");
  $("edit-title").textContent = actions[action];
  $("edit-label").textContent = label;
  input.value = value;
  input.maxLength = action === "transfer" ? 16 : 60;
  input.pattern = action === "transfer" ? "[A-Za-z0-9_\\-]{16}" : ".*\\S.*";
  dialog.returnValue = "";
  dialog.addEventListener("close", () => {
    if (dialog.returnValue === "save") run(button, () => save(account.id, action, input.value.trim()));
  }, { once: true });
  dialog.showModal();
}

async function save(id, action, value) {
  const key = JSON.stringify([id, action, value]);
  const request = pendingChanges.get(key) || crypto.randomUUID();
  pendingChanges.set(key, request);
  await call("change", { id, action, value, request });
  pendingChanges.delete(key);
  notice(actions[action] + "을 저장했어요.");
  await load();
}
