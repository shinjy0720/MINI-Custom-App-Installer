// MINI Custom App Installer — 텔레그램 접속 승인 서버 (Cloudflare Worker + KV)
//
// 앱:  POST /request {device,nick,app,ver} → {id}          관리자 텔레그램에 [1시간][2시간][12시간][24시간][무제한][거절] 버튼
//      GET  /status?id=&device=           → {state, token}  state: pending | approved | rejected | expired
//      POST /check  {device,token}        → {ok}             취소·만료 확인(인터넷 될 때)
// 설정: GET /setup?code=ADMIN_CODE         → 서명 키 생성(처음 한 번), 텔레그램 웹훅 등록, 공개키 표시
//      GET /pubkey                         → 공개키(SPKI base64)
// 텔레그램(웹훅 /tg): /admin <ADMIN_CODE> (관리자 등록), /list (승인 목록 + 취소 버튼), 버튼 눌림 처리
//
// 바인딩: KV 이름 ACCESS. 비밀값(Secrets): BOT_TOKEN (BotFather), ADMIN_CODE (아무 긴 문자열, 직접 정함)
//
// 승인 증서 = base64url(JSON) "." base64url(ECDSA P-256 / SHA-256 서명, r||s 64바이트)
//   JSON {"d":기기,"n":닉네임,"t":"1h"|"2h"|"12h"|"24h"|"inf"|"once","iat":ms,"exp":ms|0,"rid":요청ID}
//   t:"once" = 1회성(앱이 저장 안 하고 메모리에만 — 앱 끄면 해제)

const TYPES = { "1h": ["1시간", 3600e3], "2h": ["2시간", 7200e3], "12h": ["12시간", 43200e3], "24h": ["24시간", 86400e3], "inf": ["무제한", 0], "once": ["1회성", 86400e3] };
// "once": 1회성(이번 실행만). 토큰에 t:"once" 가 들어가 앱이 저장하지 않고 메모리에만 둔다(앱 끄면 해제).
// 뒤 숫자는 서버측 만료 상한(24h 안전장치). 세션 시간제한을 없애려면 0 으로.
const PENDING_TTL = 24 * 3600;      // 요청은 하루 보관
const json = (o, s = 200) => new Response(JSON.stringify(o), { status: s, headers: { "content-type": "application/json; charset=utf-8" } });
const b64u = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)));
const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const unb64u = (s) => unb64(s.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((s.length + 3) % 4));
const rid = () => [...crypto.getRandomValues(new Uint8Array(12))].map((b) => b.toString(16).padStart(2, "0")).join("");
const esc = (s) => String(s).replace(/[&<>]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;" })[c]);

async function sha256hex(s) {
  const h = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(h)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function keys(env, create) {
  let priv = await env.ACCESS.get("key:priv"), pub = await env.ACCESS.get("key:pub");
  if ((!priv || !pub) && create) {
    const kp = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
    priv = b64(await crypto.subtle.exportKey("pkcs8", kp.privateKey));
    pub = b64(await crypto.subtle.exportKey("spki", kp.publicKey));
    await env.ACCESS.put("key:priv", priv);
    await env.ACCESS.put("key:pub", pub);
  }
  return priv && pub ? { priv, pub } : null;
}

async function sign(env, obj) {
  const k = await keys(env, false);
  const key = await crypto.subtle.importKey("pkcs8", unb64(k.priv), { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const payload = new TextEncoder().encode(JSON.stringify(obj));
  const sig = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, payload);
  return b64u(payload) + "." + b64u(sig);
}

async function tg(env, method, body) {
  const r = await fetch(`https://api.telegram.org/bot${env.BOT_TOKEN}/${method}`, {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body),
  });
  return r.json();
}

const fmtLeft = (exp, now) => {
  if (!exp) return "무제한";
  const m = Math.max(0, Math.round((exp - now) / 60000));
  return `${Math.floor(m / 60)}시간 ${m % 60}분 남음`;
};

async function listGrants(env, now) {
  const out = [];
  let cursor;
  do {
    const page = await env.ACCESS.list({ prefix: "dev:", cursor });
    for (const k of page.keys) {
      const g = JSON.parse((await env.ACCESS.get(k.name)) || "null");
      if (g && !g.revoked && (g.exp === 0 || g.exp > now)) out.push({ device: k.name.slice(4), ...g });
    }
    cursor = page.list_complete ? null : page.cursor;
  } while (cursor);
  return out;
}

async function onRequest(req, env) {
  const b = await req.json().catch(() => ({}));
  const device = String(b.device || ""), nick = String(b.nick || "").trim();
  if (!/^[A-Za-z0-9-]{8,64}$/.test(device)) return json({ error: "기기 ID 가 올바르지 않습니다." }, 400);
  if (!nick || nick.length > 20) return json({ error: "닉네임을 1~20자로 넣으세요." }, 400);
  const admin = await env.ACCESS.get("admin");
  if (!admin) return json({ error: "관리자가 아직 설정되지 않았습니다." }, 503);
  if (await env.ACCESS.get("rl:" + device)) return json({ error: "잠시 후 다시 요청하세요(30초)." }, 429);
  await env.ACCESS.put("rl:" + device, "1", { expirationTtl: 60 });
  const id = rid();
  const app = String(b.app || "?").slice(0, 10), ver = String(b.ver || "?").slice(0, 20);
  const text = `🔐 <b>접속 요청</b>\n닉네임: <b>${esc(nick)}</b>\n앱: ${esc(app)} v${esc(ver)}\n기기: <code>${esc(device.slice(0, 8))}</code>`;
  const m = await tg(env, "sendMessage", {
    chat_id: admin, text, parse_mode: "HTML",
    reply_markup: { inline_keyboard: [
      [{ text: "1시간", callback_data: `a|${id}|1h` }, { text: "2시간", callback_data: `a|${id}|2h` }],
      [{ text: "12시간", callback_data: `a|${id}|12h` }, { text: "24시간", callback_data: `a|${id}|24h` }],
      [{ text: "무제한", callback_data: `a|${id}|inf` }, { text: "1회성", callback_data: `a|${id}|once` }],
      [{ text: "거절", callback_data: `a|${id}|no` }],
    ] },
  });
  if (!m.ok) return json({ error: "텔레그램으로 보내지 못했습니다." }, 502);
  await env.ACCESS.put("req:" + id, JSON.stringify({ id, device, nick, app, ver, state: "pending", ts: Date.now(), text }),
    { expirationTtl: PENDING_TTL });
  return json({ id });
}

async function onStatus(url, env) {
  const id = url.searchParams.get("id") || "", device = url.searchParams.get("device") || "";
  const r = JSON.parse((await env.ACCESS.get("req:" + id)) || "null");
  if (!r || r.device !== device) return json({ state: "expired" });
  return json(r.state === "approved" ? { state: r.state, token: r.token, type: r.type } : { state: r.state });
}

async function onCheck(req, env) {
  const b = await req.json().catch(() => ({}));
  const device = String(b.device || ""), token = String(b.token || "");
  const g = JSON.parse((await env.ACCESS.get("dev:" + device)) || "null");
  let p = null;
  try { p = JSON.parse(new TextDecoder().decode(unb64u(token.split(".")[0]))); } catch (e) {}
  const now = Date.now();
  if (!g || !p || g.revoked || g.rid !== p.rid) return json({ ok: false, reason: "revoked" });
  if (g.exp && g.exp <= now) return json({ ok: false, reason: "expired" });
  return json({ ok: true });
}

async function onTelegram(req, env) {
  const want = (await sha256hex("tg:" + env.ADMIN_CODE)).slice(0, 48);
  if (req.headers.get("X-Telegram-Bot-Api-Secret-Token") !== want) return new Response("no", { status: 401 });
  const u = await req.json();
  const admin = await env.ACCESS.get("admin");
  const now = Date.now();

  if (u.message && u.message.text) {
    const chat = String(u.message.chat.id), t = u.message.text.trim();
    if (t.startsWith("/admin")) {
      const ok = t.slice(6).trim() === env.ADMIN_CODE;
      if (ok) await env.ACCESS.put("admin", chat);
      await tg(env, "sendMessage", { chat_id: chat, text: ok ? "✅ 관리자로 등록됐습니다. 이제 접속 요청이 여기로 옵니다." : "❌ 코드가 틀렸습니다." });
    } else if (chat === admin && (t.startsWith("/list") || t.startsWith("/revoke"))) {
      const gs = await listGrants(env, now);
      if (!gs.length) await tg(env, "sendMessage", { chat_id: chat, text: "승인된 기기가 없습니다." });
      else await tg(env, "sendMessage", {
        chat_id: chat,
        text: "승인 목록 (누르면 취소)\n" + gs.map((g) => `• ${g.nick} — ${fmtLeft(g.exp, now)} (${g.device.slice(0, 8)})`).join("\n"),
        reply_markup: { inline_keyboard: gs.slice(0, 50).map((g) => [{ text: `취소: ${g.nick} (${g.device.slice(0, 8)})`, callback_data: `r|${g.device}` }]) },
      });
    } else if (chat === admin) {
      await tg(env, "sendMessage", { chat_id: chat, text: "명령: /list — 승인 목록(취소 버튼)" });
    }
    return new Response("ok");
  }

  const cq = u.callback_query;
  if (cq && cq.message && String(cq.message.chat.id) === admin) {
    const [kind, a, b] = String(cq.data || "").split("|");
    let note = "";
    if (kind === "a") {
      const r = JSON.parse((await env.ACCESS.get("req:" + a)) || "null");
      if (!r) note = "만료된 요청입니다.";
      else if (r.state !== "pending") note = "이미 처리했습니다.";
      else if (b === "no") {
        r.state = "rejected";
        await env.ACCESS.put("req:" + a, JSON.stringify(r), { expirationTtl: PENDING_TTL });
        note = "거절했습니다.";
        await tg(env, "editMessageText", { chat_id: admin, message_id: cq.message.message_id, parse_mode: "HTML", text: r.text + "\n\n❌ 거절" });
      } else if (TYPES[b]) {
        const exp = TYPES[b][1] ? now + TYPES[b][1] : 0;
        const token = await sign(env, { d: r.device, n: r.nick, t: b, iat: now, exp, rid: r.id });
        Object.assign(r, { state: "approved", token, type: b });
        await env.ACCESS.put("req:" + a, JSON.stringify(r), { expirationTtl: PENDING_TTL });
        await env.ACCESS.put("dev:" + r.device, JSON.stringify({ nick: r.nick, type: b, exp, rid: r.id, at: now, revoked: false }));
        note = `${TYPES[b][0]} 승인했습니다.`;
        await tg(env, "editMessageText", { chat_id: admin, message_id: cq.message.message_id, parse_mode: "HTML", text: r.text + `\n\n✅ ${TYPES[b][0]} 승인` });
      }
    } else if (kind === "r") {
      const g = JSON.parse((await env.ACCESS.get("dev:" + a)) || "null");
      if (g) { g.revoked = true; await env.ACCESS.put("dev:" + a, JSON.stringify(g)); note = `${g.nick} 승인을 취소했습니다.`; }
      else note = "없는 기기입니다.";
      if (g) await tg(env, "sendMessage", { chat_id: admin, text: `🚫 ${g.nick} (${a.slice(0, 8)}) 승인 취소 — 앱이 다음에 인터넷에 연결될 때 잠깁니다.` });
    }
    await tg(env, "answerCallbackQuery", { callback_query_id: cq.id, text: note });
  } else if (cq) {
    await tg(env, "answerCallbackQuery", { callback_query_id: cq.id, text: "관리자만 누를 수 있습니다." });
  }
  return new Response("ok");
}

async function onSetup(url, env) {
  if (!env.BOT_TOKEN || !env.ADMIN_CODE || !env.ACCESS) return new Response("BOT_TOKEN / ADMIN_CODE 비밀값과 ACCESS KV 바인딩을 먼저 넣으세요.", { status: 500 });
  if (url.searchParams.get("code") !== env.ADMIN_CODE) return new Response("code 가 틀렸습니다.", { status: 403 });
  const k = await keys(env, true);
  const secret = (await sha256hex("tg:" + env.ADMIN_CODE)).slice(0, 48);
  const wh = await tg(env, "setWebhook", { url: url.origin + "/tg", secret_token: secret, allowed_updates: ["message", "callback_query"] });
  await tg(env, "setMyCommands", { commands: [{ command: "list", description: "승인 목록 / 취소" }] });
  const me = await tg(env, "getMe", {});
  return new Response(
    `웹훅: ${wh.ok ? "등록됨" : "실패 " + JSON.stringify(wh)}\n봇: @${me.result ? me.result.username : "?"}\n\n` +
    `다음: 텔레그램에서 봇에게  /admin ${"<ADMIN_CODE>"}  를 보내 관리자로 등록하세요.\n\n` +
    `앱에 넣을 값 (GitHub 저장소 → Settings → Secrets and variables → Actions → Variables)\n` +
    `AUTH_URL    = ${url.origin}\nAUTH_PUBKEY = ${k.pub}\n`,
    { headers: { "content-type": "text/plain; charset=utf-8" } });
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    try {
      if (url.pathname === "/request" && req.method === "POST") return await onRequest(req, env);
      if (url.pathname === "/status") return await onStatus(url, env);
      if (url.pathname === "/check" && req.method === "POST") return await onCheck(req, env);
      if (url.pathname === "/tg" && req.method === "POST") return await onTelegram(req, env);
      if (url.pathname === "/setup") return await onSetup(url, env);
      if (url.pathname === "/pubkey") { const k = await keys(env, false); return new Response(k ? k.pub : "", { status: k ? 200 : 404 }); }
      return new Response("MINI Custom App Installer access server", { status: 200 });
    } catch (e) {
      return json({ error: "서버 오류: " + e.message }, 500);
    }
  },
};
