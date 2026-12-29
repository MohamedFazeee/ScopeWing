(function () {
  "use strict";

  const scope = window.ScopeWing;
  const params = new URLSearchParams(location.search);
  const symbol = (params.get("symbol") || "").trim();
  const message = document.getElementById("check-message");
  const factorsRoot = document.getElementById("personalised-factors");
  const watchlistButton = document.getElementById("add-watchlist-button");

  function loginUrl() {
    const returnUrl = location.pathname + location.search;
    return "/login.html?returnUrl=" + encodeURIComponent(returnUrl);
  }

  function showMessage(text, isError) {
    message.textContent = text;
    message.classList.toggle("error", Boolean(isError));
    message.classList.toggle("success", !isError);
    message.classList.remove("hidden");
  }

  function renderFactors(factors) {
    factorsRoot.replaceChildren();
    factors.forEach(function (factor) {
      const status = String(factor.status || "PARTIAL").toUpperCase();
      const tone = status === "MATCH" ? "match" : status === "MISMATCH" ? "mismatch" : "partial";
      const card = document.createElement("article");
      card.className = "personalised-factor factor-" + tone;
      const heading = document.createElement("div");
      heading.className = "factor-heading";
      const title = document.createElement("h3");
      title.textContent = factor.name || "Factor";
      const badge = document.createElement("span");
      badge.className = "badge " + (tone === "match" ? "badge-green" : tone === "mismatch" ? "badge-red" : "badge-amber");
      badge.textContent = status === "MATCH" ? "Why it matched" : status === "MISMATCH" ? "Why score is lower" : "Partial comparison";
      heading.append(title, badge);
      const values = document.createElement("dl");
      values.className = "factor-values";
      [
        ["Your preference", factor.userPreference],
        ["Company value", factor.stockValue]
      ].forEach(function (entry) {
        const group = document.createElement("div");
        const label = document.createElement("dt");
        label.textContent = entry[0];
        const value = document.createElement("dd");
        value.textContent = entry[1] || "Not available";
        group.append(label, value);
        values.appendChild(group);
      });
      const reason = document.createElement("p");
      reason.className = "factor-reason";
      reason.textContent = factor.reason || "No comparison explanation was provided.";
      card.append(heading, values, reason);
      factorsRoot.appendChild(card);
    });
  }

  function renderCheck(result) {
    document.title = (result.companyName || result.symbol) + " · Personalised Check | ScopeWing";
    document.getElementById("check-company-name").textContent = result.companyName || result.symbol;
    document.getElementById("check-mark").textContent = (result.symbol || symbol).slice(0, 3).toUpperCase();
    document.getElementById("check-symbol").textContent = result.symbol || symbol;
    document.getElementById("check-price").textContent = scope.formatINR(result.livePrice);
    document.getElementById("check-volume").textContent = Number(result.liveVolume || 0).toLocaleString("en-IN");
    const ticker = String(result.symbol || symbol).replace(/-(EQ|BE|BL|BZ)$/i, "");
    const companyUrl = "/company.html?q=" + encodeURIComponent(ticker);
    document.getElementById("company-breadcrumb").href = companyUrl;
    document.getElementById("back-company-link").href = companyUrl;

    const score = Math.max(0, Math.min(100, Number(result.overallScore) || 0));
    document.getElementById("overall-score").firstChild.nodeValue = String(score);
    document.getElementById("score-progress").setAttribute("aria-valuenow", String(score));
    document.getElementById("score-fill").style.width = score + "%";
    const label = document.getElementById("match-label");
    label.textContent = result.matchLabel || "Partial Match";
    label.className = "match-badge badge " + (score >= 75 ? "badge-green" : score >= 50 ? "badge-amber" : "badge-red");
    const partials = (result.factors || []).filter(function (factor) { return factor.status === "PARTIAL"; }).length;
    document.getElementById("check-status").textContent = partials
      ? partials + " of " + (result.factors || []).length + " factors partial"
      : "Comparison complete";
    document.getElementById("check-status").className = "badge " + (partials ? "badge-amber" : "badge-green");
    renderFactors(result.factors || []);
    document.getElementById("fundamentals-source-note").textContent = result.fundamentalsSource
      && result.fundamentalsSource !== "Not available"
      ? "Market cap and P/E source: " + result.fundamentalsSource + ". These fundamentals are separate from the live Angel One price and volume quote."
      : "No imported market-cap or P/E data was available. Angel One's live quote does not provide those fundamentals.";
    watchlistButton.dataset.symbol = ticker;
  }

  watchlistButton.addEventListener("click", async function () {
    if (!scope.getToken()) {
      location.assign(loginUrl());
      return;
    }
    watchlistButton.disabled = true;
    try {
      await scope.api("/api/watchlist", {
        method: "POST",
        body: { symbol: watchlistButton.dataset.symbol }
      });
      watchlistButton.textContent = "✓ Added to Watchlist";
      showMessage("Company added to your watchlist.", false);
    } catch (error) {
      if (!scope.getToken()) {
        location.assign(loginUrl());
        return;
      }
      showMessage("Could not add this company to your watchlist: " + error.message, true);
    } finally {
      watchlistButton.disabled = false;
    }
  });

  async function loadCheck() {
    if (!scope.getToken()) {
      location.replace(loginUrl());
      return;
    }
    if (!symbol || !/^[A-Za-z0-9][A-Za-z0-9._-]{0,31}$/.test(symbol)) {
      showMessage("A valid company ticker is required to run this check.", true);
      document.getElementById("check-status").textContent = "Ticker required";
      return;
    }
    try {
      const result = await scope.api("/api/personalised-check?symbol=" + encodeURIComponent(symbol));
      renderCheck(result);
    } catch (error) {
      if (!scope.getToken()) {
        location.replace(loginUrl());
        return;
      }
      document.getElementById("check-status").textContent = "Check unavailable";
      document.getElementById("check-status").className = "badge badge-red";
      showMessage("The personalised check could not be completed: " + error.message, true);
    }
  }

  loadCheck();
})();
