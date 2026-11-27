// Toolbar button: enabled on the listed sites (see SITES in common.js), or on any web page when
// "Enable on all websites" is on; greyed out elsewhere. If a tab's URL is unknown, stay enabled.
async function updateIcon(tabId, url) {
  if (!url || isSendable(await loadCfg(), url)) browser.action.enable(tabId);
  else browser.action.disable(tabId);
}
const refreshIcons = () => browser.tabs.query({}).then((tabs) => tabs.forEach((t) => updateIcon(t.id, t.url)));

browser.tabs.onUpdated.addListener((id, change, tab) => updateIcon(id, tab.url));
browser.tabs.onActivated.addListener(async ({ tabId }) => updateIcon(tabId, (await browser.tabs.get(tabId)).url));
refreshIcons();

// The right-click entry only appears on links to the enabled sites.
const menuPatterns = (cfg) => (cfg.allSites ? ["http://*/*", "https://*/*"] : SITES.map((s) => `*://*.${s}/*`));
async function updateMenu() {
  try { await browser.contextMenus.update("drop-link", { targetUrlPatterns: menuPatterns(await loadCfg()) }); } catch {}
}
updateMenu();
browser.storage.onChanged.addListener((ch) => { if (ch.allSites) { refreshIcons(); updateMenu(); } });

browser.runtime.onInstalled.addListener(async () => {
  browser.contextMenus.create({
    id: "drop-link",
    title: "Send to TV (Video Dropper)",
    contexts: ["link"],
    targetUrlPatterns: menuPatterns(await loadCfg()),
  });
});

// Feedback for the right-click menu, which has no popup: a short badge on the
// toolbar button, with the message as its tooltip.
const DEFAULT_TITLE = "Send this page to the TV (Video Dropper)";
let badgeTimer;
function flash(text, color, msg) {
  browser.action.setBadgeText({ text });
  browser.action.setBadgeBackgroundColor({ color });
  browser.action.setTitle({ title: msg });
  clearTimeout(badgeTimer);
  badgeTimer = setTimeout(() => {
    browser.action.setBadgeText({ text: "" });
    browser.action.setTitle({ title: DEFAULT_TITLE });
  }, 6000);
}

async function showPreferences(warning) {
  await browser.storage.local.set({ warning });
  browser.runtime.openOptionsPage();
}

async function handleSend(url) {
  const cfg = await loadCfg();
  if (!isSendable(cfg, url)) return flash("!", "#d33", isLinkUrl(url) ? "This site isn't enabled. Switch on “Enable on all websites” in the preferences." : "That isn't a web link.");
  const r = await sendDrop(cfg, url);
  switch (r.kind) {
    case "ok":
      await browser.storage.local.remove("warning");
      return flash("✓", "#2a9d4b", r.msg);
    case "config": // not configured yet
    case "trust":  // certificate not accepted yet
    case "auth":   // wrong password
      return showPreferences(r.msg);
    default:       // TV unreachable etc.
      return flash("!", "#d33", r.msg);
  }
}

browser.contextMenus.onClicked.addListener((info) => {
  if (info.menuItemId === "drop-link") handleSend(info.linkUrl);
});

browser.runtime.onMessage.addListener((msg) => {
  if (msg && msg.type === "test") return loadCfg().then(testConnection);
});
