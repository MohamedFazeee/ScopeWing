(function () {
  "use strict";
  const form = document.getElementById("home-search");
  const input = document.getElementById("company-search");
  if (form && input) {
    form.addEventListener("submit", function (event) {
      event.preventDefault();
      const query = input.value.trim();
      if (query.length >= 2) location.href = "/company.html?q=" + encodeURIComponent(query);
      else input.focus();
    });
    document.querySelectorAll("[data-search]").forEach(function (button) {
      button.addEventListener("click", function () {
        location.href = "/company.html?q=" + encodeURIComponent(button.dataset.search);
      });
    });
  }

  function safeLink(raw) {
    try {
      const url = new URL(raw);
      return url.protocol === "https:" || url.protocol === "http:" ? url.href : null;
    } catch (_error) {
      return null;
    }
  }

  function addFeedItem(root, item) {
    const url = safeLink(item.url);
    const entry = document.createElement("article");
    entry.className = "feed-headline";
    const title = document.createElement(url ? "a" : "span");
    title.textContent = item.title;
    if (url) { title.href = url; title.target = "_blank"; title.rel = "noopener noreferrer"; }
    const meta = document.createElement("span");
    const date = item.publishedAt ? new Date(item.publishedAt).toLocaleDateString("en-IN") : "Date not supplied";
    const tag = item.tag === "OFFICIAL" ? "Official feed" : "Unverified headline";
    meta.textContent = (item.sourceName || "RSS source") + " · " + date + " · " + tag;
    entry.append(title, meta);
    root.appendChild(entry);
  }

  document.querySelectorAll("[data-news-feed]").forEach(async function (root) {
    try {
      const feed = await window.ScopeWing.api("/api/news/" + encodeURIComponent(root.dataset.newsFeed));
      if (!feed.checked || !feed.items || !feed.items.length) {
        const status = document.createElement("span");
        status.className = "feed-status";
        status.textContent = "Live feed unavailable or no recent items. Verify at the official source.";
        root.appendChild(status);
        return;
      }
      feed.items.slice(0, 2).forEach(function (item) { addFeedItem(root, item); });
    } catch (_error) {
      const status = document.createElement("span");
      status.className = "feed-status";
      status.textContent = "Live RSS feed not connected. Use the linked official source.";
      root.appendChild(status);
    }
  });
})();
