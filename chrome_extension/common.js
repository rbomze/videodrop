// Shared by background script and popup.
// https: use TLS (self-signed certificate on the TV). certTrusted: the "ip:port" for which a
// request over https has succeeded, i.e. the user has accepted the certificate in the browser.
const DEFAULTS = { ip: "", port: 8765, token: "changeme", https: true, certTrusted: "", allSites: false };

const loadCfg = () => browser.storage.local.get(DEFAULTS);

const validHost = (h) => /^[A-Za-z0-9.-]+$/.test(h || "");
const validPort = (p) => Number.isInteger(+p) && +p >= 1 && +p <= 65535;

// A web page or link (the TV decides which app, if any, opens it).
function isLinkUrl(str) {
  try { return /^https?:$/.test(new URL(str).protocol); } catch { return false; }
}

// The sites the Video Drop app on the TV knows out of the box (its built-in services.json).
// Keep this list in step with that file.
const SITES = ["youtube.com", "youtu.be", "zdf.de", "ardmediathek.de", "arte.tv", "disneyplus.com", "netflix.com",
               "app.primevideo.com", "watch.amazon.com", "watch.amazon.de", "watch.amazon.co.uk", "watch.amazon.co.jp"];
const isSiteHost = (h) => SITES.some((s) => h === s || h.endsWith("." + s));

// May this page or link be sent? Listed sites always; any web page when "all websites" is switched on.
function isSendable(cfg, str) {
  return isLinkUrl(str) && (cfg.allSites || isSiteHost(new URL(str).hostname));
}

const scheme = (cfg) => (cfg.https ? "https" : "http");
const trustKey = (cfg) => `${cfg.ip}:${cfg.port}`;
// HTTPS is on but the certificate of this ip:port hasn't been verified yet.
const needsTrust = (cfg) => cfg.https && cfg.certTrusted !== trustKey(cfg);

const TRUST_MSG = "Trust the TV's certificate first: click “Trust certificate”, on the browser's warning page click “Advanced” and then “Proceed to … (unsafe)”, then come back and press “Test connection”.";

// The address requests go to. The link travels in the request body and the password in the
// X-Token header, so neither is part of the URL.
const dropUrl = (cfg) => `${scheme(cfg)}://${cfg.ip || "<tv-ip>"}:${cfg.port}/`;

// The address opened by "Trust certificate…": a plain page that needs no password.
const trustUrl = (cfg) => dropUrl(cfg);

// "testurl" is a placeholder link the receiver answers with "ok" (when the password is right)
// instead of opening anything. Used for the connection test.
const TEST_URL = "testurl";

// Sends the link (or TEST_URL) to the receiver.
const dropRequest = (cfg, link) =>
  fetchOnce(dropUrl(cfg), { method: "POST", headers: { "Content-Type": "text/plain; charset=utf-8", "X-Token": cfg.token }, body: link });

// Single request with a timeout.
async function fetchOnce(url, opts = {}) {
  const ctl = new AbortController();
  const timer = setTimeout(() => ctl.abort(), 6000);
  try { return await fetch(url, { ...opts, signal: ctl.signal }); }
  finally { clearTimeout(timer); }
}

// kind: ok | config | trust | auth | unreachable | other
async function sendDrop(cfg, link) {
  if (!validHost(cfg.ip)) return { ok: false, kind: "config", msg: "Enter the TV's IP address to get started." };
  if (!validPort(cfg.port)) return { ok: false, kind: "config", msg: "The port is invalid (1–65535)." };
  if (needsTrust(cfg)) return { ok: false, kind: "trust", msg: TRUST_MSG };
  try {
    const r = await dropRequest(cfg, link);
    const body = (await r.text()).trim();
    if (r.ok) return { ok: true, kind: "ok", msg: body.startsWith("ok ") ? `Sent to ${body.slice(3)} ▶` : "Sent to TV ▶" };
    if (r.status === 403) return { ok: false, kind: "auth", msg: "The TV rejected the password. Make sure it matches the one in Video Drop. Repeated failures get this computer blocked for 4 minutes." };
    if (r.status === 404) return { ok: false, kind: "other", msg: "The TV has no app for this link." };
    if (r.status === 503) return { ok: false, kind: "other", msg: body.startsWith("not installed: ") ? `${body.slice(15)} is not installed on the TV.` : "The app for this link is not installed on the TV." };
    if (r.status === 422) return { ok: false, kind: "other", msg: body.startsWith("cannot open this link: ") ? `${body.slice(23)} on the TV cannot open this link.` : "The app on the TV cannot open this link." };
    return { ok: false, kind: "other", msg: `The TV answered with HTTP ${r.status}.` };
  } catch (e) {
    return { ok: false, kind: "unreachable", msg: `TV not reachable at ${cfg.ip}:${cfg.port}. Is it on, and is Video Drop running?` + (cfg.https ? " If you reinstalled it, its certificate changed: trust it again in Preferences." : "") };
  }
}

// Check used by the Preferences "Test connection" button: asks the receiver to confirm the
// password with the placeholder link "testurl", so the TV never opens anything. A wrong
// password is refused. Over https a success also proves the certificate has been accepted.
async function testConnection(cfg) {
  if (!validHost(cfg.ip)) return { ok: false, msg: "Enter the TV's IP address first." };
  if (!validPort(cfg.port)) return { ok: false, msg: "The port is invalid (1–65535)." };
  try {
    const r = await dropRequest(cfg, TEST_URL);
    const body = await r.text();
    if (cfg.https) await browser.storage.local.set({ certTrusted: trustKey(cfg) }); // TLS worked
    if (r.ok) return { ok: true, msg: "✓ Connected – the TV is reachable and accepted the password." + (cfg.https ? " Certificate trusted." : "") };
    if (r.status === 403) return { ok: false, msg: "✗ The TV rejected the password." };
    return { ok: false, msg: `The TV answered HTTP ${r.status}: ${body}` };
  } catch (e) {
    if (cfg.https) return { ok: false, msg: `✗ No secure connection to ${cfg.ip}:${cfg.port}. If you haven't yet, click “Trust certificate” and proceed past the warning page (Advanced → Proceed); otherwise check that the TV is on and Video Drop is running.` };
    return { ok: false, msg: `✗ No answer from ${cfg.ip}:${cfg.port} (${e.name}: ${e.message}).` };
  }
}
