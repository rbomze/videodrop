// Service worker: keeps the toolbar button in step with the current page. It can be stopped by
// the browser whenever it is idle, so the listeners are registered at the top level.
importScripts("shim.js", "common.js");

// Toolbar button: enabled on the listed sites (see SITES in common.js), or on any web page when
// "Enable on all websites" is on; greyed out elsewhere. If a tab's URL is unknown, stay enabled.
async function updateIcon(tabId, url) {
  if (!url || isSendable(await loadCfg(), url)) browser.action.enable(tabId);
  else browser.action.disable(tabId);
}
const refreshIcons = () => browser.tabs.query({}).then((tabs) => tabs.forEach((t) => updateIcon(t.id, t.url)));
browser.storage.onChanged.addListener((ch) => { if (ch.allSites) refreshIcons(); });

browser.tabs.onUpdated.addListener((id, change, tab) => updateIcon(id, tab.url));
browser.tabs.onActivated.addListener(async ({ tabId }) => updateIcon(tabId, (await browser.tabs.get(tabId)).url));
browser.tabs.query({}).then((tabs) => tabs.forEach((t) => updateIcon(t.id, t.url)));
