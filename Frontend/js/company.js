(function () {
  "use strict";

  const data = window.ScopeWingData;
  const params = new URLSearchParams(location.search);
  const query = params.get("q") || "";
  const company = data.resolveCompany(query);
  const mark = document.getElementById("company-mark");
  const name = document.getElementById("company-name");
  const verify = document.getElementById("company-verification");
  const news = document.getElementById("company-news");
  const metrics = document.getElementById("company-metrics");
  const summary = document.getElementById("company-summary");
  const lock = document.getElementById("personalized-lock");
  const riskPanel = document.getElementById("personalized-risk");
  const personalCheckForm = document.getElementById("personal-check-form");
  const personalCheckMessage = document.getElementById("personal-check-message");
  const personalizedContext = document.getElementById("personalized-context");
  let chartCompany = company;
  let chartPriceSeries = null;
  let chartDataSource = null;

  function addMetric(label, value, hint) {
    const card = document.createElement("article");
    card.className = "metric-card";
    const title = document.createElement("span"); title.className = "metric-label"; title.textContent = label;
    const amount = document.createElement("strong"); amount.textContent = value;
    const note = document.createElement("span"); note.className = "metric-hint"; note.textContent = hint;
    card.append(title, amount, note); metrics.appendChild(card);
  }

  function renderWatchlistAction(symbol) {
    if (!symbol) return;
    const summaryCard = document.querySelector(".company-summary");
    let control = document.getElementById("watchlist-control");
    if (!control) {
      control = document.createElement("div");
      control.id = "watchlist-control";
      control.className = "watchlist-control";
      const button = document.createElement("button");
      button.id = "watchlist-button";
      button.className = "button button-outline";
      button.type = "button";
      button.textContent = "＋ Add to watchlist";
      button.setAttribute("aria-live", "polite");
      const status = document.createElement("p");
      status.id = "watchlist-message";
      status.className = "small-muted hidden";
      status.setAttribute("role", "status");
      status.setAttribute("aria-live", "polite");
      control.append(button, status);
      summaryCard.appendChild(control);
      button.addEventListener("click", async function () {
        if (!window.ScopeWing.getToken()) {
          location.href = "/login.html";
          return;
        }
        button.disabled = true;
        status.classList.add("hidden");
        try {
          await window.ScopeWing.api("/api/watchlist", {
            method: "POST",
            body: { symbol: button.dataset.symbol }
          });
          button.textContent = "✓ Added to watchlist";
          status.textContent = "Saved to your profile watchlist.";
          status.classList.add("success");
          status.classList.remove("hidden");
        } catch (error) {
          button.textContent = "＋ Add to watchlist";
          status.textContent = "Could not save this company: " + error.message;
          status.classList.remove("success", "hidden");
        } finally {
          button.disabled = false;
        }
      });
    }
    const button = document.getElementById("watchlist-button");
    const listingSymbol = String(symbol).replace(/-(EQ|BE|BL|BZ)$/i, "");
    button.dataset.symbol = listingSymbol;
    button.setAttribute("aria-label", "Add " + listingSymbol + " to your watchlist");
  }

  function renderMarketMetrics(quote) {
    const formatValue = function (value, decimals, suffix) {
      const number = Number(value);
      return value == null || !Number.isFinite(number) ? "N/A" : number.toFixed(decimals) + (suffix || "");
    };
    metrics.replaceChildren();
    [
      ["Open", formatValue(quote && quote.open, 2)],
      ["Day high", formatValue(quote && quote.dayHigh, 2)],
      ["Day low", formatValue(quote && quote.dayLow, 2)],
      ["Previous close", formatValue(quote && quote.previousClose, 2)],
      ["Volume", quote && Number.isFinite(Number(quote.latestVolume))
        ? Number(quote.latestVolume).toLocaleString("en-IN") : "N/A"]
    ].forEach(function (entry) {
      addMetric(entry[0], entry[1], entry[1] === "N/A" ? "Not available from live quote" : "Current session");
    });
  }

  function renderUnavailableMetrics(hint) {
    metrics.replaceChildren();
    ["Open", "Day high", "Day low", "Previous close", "Volume"].forEach(function (label) {
      addMetric(label, "N/A", hint);
    });
  }

  function setMarketDataStatus(title, note, badgeText, badgeClass) {
    document.getElementById("market-data-status").textContent = title;
    document.getElementById("market-data-note").textContent = note;
    const badge = document.getElementById("market-data-badge");
    badge.textContent = badgeText;
    badge.className = "badge " + badgeClass;
  }

  function clearUnavailableQuote(message) {
    document.querySelector(".quote-label").textContent = "Market price";
    document.getElementById("company-price").textContent = "—";
    document.getElementById("company-volume").textContent = "Volume unavailable";
    const change = document.getElementById("company-change");
    change.textContent = message;
    change.classList.remove("negative", "positive");
    renderUnavailableMetrics("No live quote available");
    document.querySelector(".chart-card").classList.add("hidden");
    chartCompany = null;
    chartPriceSeries = null;
  }

  function addListItem(text) {
    const item = document.createElement("li"); item.textContent = text; summary.appendChild(item);
  }

  function renderSignal(title, description, label, badgeClass, url, linkLabel) {
    const row = document.createElement("article"); row.className = "signal-item";
    const icon = document.createElement("span"); icon.className = "signal-icon"; icon.textContent = "i";
    const body = document.createElement("div");
    const heading = document.createElement("h3"); heading.textContent = title;
    const copy = document.createElement("p"); copy.textContent = description;
    body.append(heading, copy);
    const tag = document.createElement("span"); tag.className = "badge " + badgeClass; tag.textContent = label;
    row.append(icon, body, tag);
    if (url) {
      const a = document.createElement("a"); a.className = "card-link"; a.href = url; a.target = "_blank"; a.rel = "noopener noreferrer"; a.textContent = linkLabel || "Official source ↗"; body.appendChild(a);
    }
    news.appendChild(row);
  }

  function renderCompany() {
    document.title = (company ? company.name : query || "Company research") + " | ScopeWing";
    if (!company) {
      name.textContent = query ? "Checking listing for " + query : "Choose a company";
      mark.textContent = query ? query.slice(0, 3).toUpperCase() : "—";
      verify.className = "badge badge-muted";
      verify.textContent = query ? "Listing lookup pending" : "Listing status pending";
      document.getElementById("company-meta").textContent = query
        ? "Resolving the exchange listing and live market data."
        : "Search a company name or ticker from the Home page.";
      setMarketDataStatus(query ? "Checking live data" : "Search for a company",
        query ? "Live market data is loading; unavailable values are not estimated."
          : "Search a listed company to load live market data.",
        query ? "Loading" : "Ready", "badge-muted");
      document.getElementById("company-price").textContent = "—";
      document.getElementById("company-volume").textContent = "Volume unavailable";
      document.getElementById("company-change").textContent = "Market quote loading";
      renderUnavailableMetrics("Waiting for live quote");
      addListItem("The exchange instrument listing and current quote are checked before market values are shown.");
      document.querySelector(".chart-card").classList.add("hidden");
      lock.classList.add("hidden");
      return;
    }
    mark.textContent = company.symbol.slice(0, 3);
    name.textContent = company.name;
    verify.textContent = "Checking live listing";
    verify.className = "badge badge-muted";
    document.getElementById("company-meta").textContent = company.exchange + " · " + company.symbol + " · Live quote loading";
    document.querySelector(".quote-label").textContent = "Live price";
    document.getElementById("company-price").textContent = "—";
    document.getElementById("company-volume").textContent = "Volume loading";
    document.getElementById("company-change").textContent = "Market quote loading";
    renderUnavailableMetrics("Waiting for live quote");
    addListItem("Live market data is loading. Verify company identity and disclosures through official exchange filings.");
    setMarketDataStatus("Checking live data", "Live values are shown only after a quote is returned.",
      "Loading", "badge-muted");
    chartCompany = null;
    chartPriceSeries = null;
    renderSignal("Exchange / regulator filings", "Open the official exchange announcement page and verify company-specific disclosures directly.", "OFFICIAL SOURCE", "badge-green", company.exchange === "BSE" ? "https://www.bseindia.com/corporates/ann.html" : "https://www.nseindia.com/companies-listing/corporate-filings-announcements", "Exchange filings ↗");
    const spikeList = document.getElementById("spike-list");
    spikeList.replaceChildren();
  }

  async function renderPersonalized() {
    if (!window.ScopeWing.getToken()) return;
    lock.classList.add("hidden");
    riskPanel.classList.remove("hidden");
  }

  function setPersonalCheckMessage(text, success) {
    personalCheckMessage.textContent = text;
    personalCheckMessage.classList.toggle("success", Boolean(success));
    personalCheckMessage.classList.remove("hidden");
  }

  personalCheckForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (!personalCheckForm.reportValidity()) return;
    if (!company && !query) {
      setPersonalCheckMessage("Choose a company before running a personalized check.", false);
      return;
    }
    const values = Object.fromEntries(new FormData(personalCheckForm).entries());
    const requestBody = {
      query: company ? company.symbol : query,
      age: Number(values.age),
      allocationAmount: Number(values.allocationAmount),
      risk: values.risk
    };
    const button = personalCheckForm.querySelector("button[type=submit]");
    button.disabled = true;
    button.textContent = "Analyzing…";
    personalCheckMessage.classList.add("hidden");
    personalizedContext.classList.add("hidden");
    const pillars = document.getElementById("risk-pillars");
    const evidenceRoot = document.getElementById("risk-evidence");
    pillars.replaceChildren();
    evidenceRoot.replaceChildren();
    try {
      const report = await window.ScopeWing.api("/api/analyze", {
        method: "POST",
        body: requestBody
      });
      const score = report.score || {};
      document.getElementById("score-pill").textContent = score.totalScore == null ? "Unavailable" : score.totalScore + " / 100";
      [
        ["Fundamentals", score.fundamentalsDeducted || 0, 30],
        ["Market activity", score.marketActivityDeducted || 0, 35],
        ["Promotion risk", score.promotionRiskDeducted || 0, 25],
        ["Profile context", score.profileMismatchDeducted || 0, 10]
      ].forEach(function (entry) {
        const card = document.createElement("article"); card.className = "risk-pillar";
        const heading = document.createElement("h3"); heading.textContent = entry[0];
        const value = document.createElement("strong"); value.textContent = "−" + entry[1] + " / " + entry[2];
        const note = document.createElement("p"); note.textContent = "Points deducted · see evidence below";
        card.append(heading, value, note); pillars.appendChild(card);
      });
      (score.evidence || []).forEach(function (entry) {
        const row = document.createElement("div"); row.className = "evidence-row";
        const finding = document.createElement("span"); finding.textContent = (entry.pillar || "Signal") + ": " + (entry.finding || entry.ruleId || "Reviewed");
        const points = document.createElement("strong"); points.textContent = entry.pointsDeducted ? "−" + entry.pointsDeducted : "0";
        row.append(finding, points); evidenceRoot.appendChild(row);
      });
      const riskLabel = values.risk === "CONSERVATIVE" ? "Low"
        : values.risk === "AGGRESSIVE" ? "High" : "Moderate";
      personalizedContext.textContent = "Scenario: age " + requestBody.age + " · "
        + window.ScopeWing.formatINR(requestBody.allocationAmount) + " allocation · " + riskLabel
        + " risk. Allocation is recorded as scenario context and does not change the company-level signal score.";
      personalizedContext.classList.remove("hidden");
      const summaryText = report.summary && report.summary.text;
      if (summaryText) setPersonalCheckMessage(summaryText, true);
      else setPersonalCheckMessage(score.note || "Check complete. Review the score and evidence below.", true);
      const reports = window.ScopeWing.listLocal("scopewing.reports");
      const reportIdentity = report.identity || {};
      reports.unshift({
        reportId: report.reportId,
        symbol: reportIdentity.matchedSymbol || (company ? company.symbol : query),
        name: reportIdentity.matchedName || (company ? company.name : query),
        generatedAt: report.generatedAt,
        score: score.totalScore
      });
      window.ScopeWing.storeLocal("scopewing.reports", reports.slice(0, 30));
    } catch (error) {
      document.getElementById("score-pill").textContent = "Unavailable";
      setPersonalCheckMessage("Personalized scoring could not complete this check: " + error.message, false);
    } finally {
      button.disabled = false;
      button.textContent = "Analyze for this profile";
    }
  });

  async function loadLiveMarketData() {
    if (!query) return;
    try {
      const requestedSymbol = company ? company.symbol : query;
      const quote = await window.ScopeWing.api("/api/market/" + encodeURIComponent(requestedSymbol));
      const isLive = quote.dataSource === "LIVE_ANGEL_ONE";
      if (!company) {
        document.title = (quote.companyName || query) + " | ScopeWing";
        name.textContent = quote.companyName || query;
        mark.textContent = (quote.symbol || query).slice(0, 3).toUpperCase();
      }
      if (!isLive) throw new Error("No live exchange quote was returned.");
      const displayCompany = {
        name: quote.companyName || (company ? company.name : query),
        symbol: quote.symbol || (company ? company.symbol : query),
        exchange: quote.exchange || (company ? company.exchange : ""),
        assetType: quote.assetType || "EQUITY",
        price: Number(quote.latestPrice),
        change: Number(quote.changePct || 0),
        spike: false
      };
      const instrumentLabel = displayCompany.assetType === "EQUITY" ? "EQ" : displayCompany.assetType;
      document.title = displayCompany.name + " | ScopeWing";
      name.textContent = displayCompany.name;
      mark.textContent = displayCompany.symbol.slice(0, 3).toUpperCase();
      verify.textContent = displayCompany.exchange + " · " + instrumentLabel;
      verify.className = "badge badge-green";
      document.getElementById("company-meta").textContent = displayCompany.exchange + " · "
        + displayCompany.symbol + " · Live Market Data";
      renderMarketMetrics(quote);
      if (displayCompany.exchange && ["EQUITY", "ETF"].includes(displayCompany.assetType)) {
        renderWatchlistAction(displayCompany.symbol);
      }
      summary.replaceChildren();
      addListItem("The displayed quote and daily candles are live market data; check the exchange for authoritative information.");
      addListItem("Company fundamentals are not included in the live quote.");
      addListItem("A statistical price or volume outlier is a prompt to verify sources, not proof of a cause or wrongdoing.");
      const spikeList = document.getElementById("spike-list");
      spikeList.replaceChildren();
      const priceSeries = Array.isArray(quote.priceSeries) ? quote.priceSeries : [];
      const detectedSpikes = priceSeries.filter(function (point) { return point.spike; });
      const spikeChip = document.createElement("span");
      spikeChip.className = "spike-chip";
      spikeChip.textContent = detectedSpikes.length
        ? detectedSpikes.length + " statistical outlier(s) in the displayed period; verify related announcements."
        : "No statistical outlier detected in the displayed period.";
      spikeList.appendChild(spikeChip);
      setMarketDataStatus("Live market data",
        "Current price, session values and daily candles from the live exchange feed.",
        quote.cacheStatus === "STALE" ? "Latest Market Data · cached" : "Latest Market Data",
        "badge-green");
      const chartBadge = document.querySelector(".chart-card .section-heading .badge");
      chartBadge.textContent = "Live Data";
      chartBadge.className = "badge badge-green";
      document.querySelector(".quote-label").textContent = "Live price";
      document.getElementById("company-price").textContent = quote.latestPrice == null
        ? "—" : window.ScopeWing.formatINR(quote.latestPrice);
      document.getElementById("company-volume").textContent = Number(quote.latestVolume || 0) > 0
        ? "Volume " + Number(quote.latestVolume).toLocaleString("en-IN")
        : "Volume unavailable";
      const change = document.getElementById("company-change");
      change.textContent = quote.changePct == null ? "Change unavailable" : (quote.changePct >= 0 ? "+" : "") + Number(quote.changePct).toFixed(2) + "%";
      change.classList.toggle("negative", Number(quote.changePct) < 0);
      change.classList.toggle("positive", quote.changePct != null && Number(quote.changePct) >= 0);
      const hasHistory = priceSeries.length > 0;
      document.querySelector(".chart-card").classList.toggle("hidden", !hasHistory);
      document.querySelector(".chart-card .eyebrow").textContent = "Market activity";
      if (hasHistory) {
        const legend = document.querySelectorAll(".chart-legend span");
        if (legend[2]) legend[2].textContent = "Amber dot: statistical outlier";
        if (legend[3]) legend[3].classList.add("hidden");
      }
      document.querySelector(".chart-footnote").textContent = hasHistory
        ? "Daily history through " + quote.latestTradeDate
          + ". Check the exchange for authoritative information."
        : "Live quote is available, but daily chart history was not returned.";
      if (hasHistory) {
        chartCompany = displayCompany;
        chartPriceSeries = priceSeries;
        chartDataSource = quote.dataSource;
        window.ScopeWingChart.draw(document.getElementById("price-chart"), chartCompany, chartPriceSeries, chartDataSource);
      } else {
        chartCompany = null;
        chartPriceSeries = null;
      }
    } catch (error) {
      setMarketDataStatus("Market data unavailable",
        "Live lookup failed (" + error.message + "). No estimated or sample values are shown.",
        "Data unavailable", "badge-muted");
      clearUnavailableQuote("Quote unavailable");
      const chartBadge = document.querySelector(".chart-card .section-heading .badge");
      chartBadge.textContent = "Data unavailable";
      chartBadge.className = "badge badge-muted";
      if (!company) {
        name.textContent = query || "Company";
        document.getElementById("company-meta").textContent = "Market lookup unavailable; no listing or current quote could be verified.";
        verify.textContent = "Not verified";
        verify.className = "badge badge-muted";
      } else {
        verify.textContent = "Live data unavailable";
        verify.className = "badge badge-muted";
        document.getElementById("company-meta").textContent =
          company.exchange + " · " + company.symbol + " · Live quote unavailable";
      }
      summary.replaceChildren();
      addListItem("Live market data could not be retrieved. Verify current prices and disclosures through official exchange sources.");
    }
  }

  async function loadCompanyNews() {
    if (!query) return;
    try {
      const result = await window.ScopeWing.api("/api/news/company?company=" + encodeURIComponent(query));
      if (result.items && result.items.length) {
        result.items.forEach(function (item) {
          const tag = item.tag === "PROMOTIONAL_HYPE" ? ["SUSPICIOUS HYPE", "badge-red"]
            : item.tag === "OFFICIAL" ? ["OFFICIAL / VERIFIED", "badge-green"]
              : ["UNVERIFIED RUMOUR", "badge-amber"];
          const date = item.publishedAt ? new Date(item.publishedAt).toLocaleDateString("en-IN") : "Date unavailable";
          renderSignal(item.title, item.rationale + " · " + date, tag[0], tag[1], item.url,
            (item.sourceName || "News source") + " ↗");
        });
      } else {
        renderSignal("Company headlines unavailable", (result.sourceNotes || []).join(" ")
          || "No recent headlines were returned. Check official exchange filings directly.",
        "NOT CHECKED", "badge-amber", "https://www.nseindia.com/companies-listing/corporate-filings-announcements", "Check NSE filings ↗");
      }
    } catch (error) {
      renderSignal("Company headlines unavailable", "The live news check could not complete: " + error.message
        + " Check official exchange filings directly.", "NOT CHECKED", "badge-amber",
      "https://www.nseindia.com/companies-listing/corporate-filings-announcements", "Check NSE filings ↗");
    }
  }

  renderCompany();
  renderPersonalized();
  loadLiveMarketData();
  loadCompanyNews();
  window.addEventListener("resize", function () {
    if (chartCompany) window.ScopeWingChart.draw(
      document.getElementById("price-chart"), chartCompany, chartPriceSeries, chartDataSource);
  });
})();
