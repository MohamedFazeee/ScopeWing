(function () {
  "use strict";

  const candidates = window.ScopeWingData.companies.filter(function (company) {
    return !company.syntheticIdentity;
  });
  const quoteBySymbol = new Map();
  const rows = document.getElementById("market-rows");
  const filter = document.getElementById("market-filter");
  const searchForm = document.getElementById("market-search-form");
  const tabs = Array.from(document.querySelectorAll("[data-market-tab]"));
  let activeTab = "overview";

  const tabLabels = {
    overview: ["Selected NSE / BSE companies", "Company snapshot"],
    highs: ["30-day price history", "Near 30-day highs"],
    lows: ["30-day price history", "Near 30-day lows"],
    gainers: ["Live daily change", "Advancing listings"],
    losers: ["Live daily change", "Declining listings"],
    spikes: ["Statistical context only", "30-day outliers"]
  };

  function isLive(quote) {
    return quote && ["LIVE_YAHOO", "LIVE_ANGEL_ONE"].includes(quote.dataSource);
  }

  function numeric(value) {
    const result = Number(value);
    return value == null || !Number.isFinite(result) ? null : result;
  }

  function quoteRange(quote) {
    if (!isLive(quote) || !Array.isArray(quote.priceSeries) || !quote.priceSeries.length) return null;
    const highs = quote.priceSeries.map(function (point) { return numeric(point.high); }).filter(Number.isFinite);
    const lows = quote.priceSeries.map(function (point) { return numeric(point.low); }).filter(Number.isFinite);
    if (!highs.length || !lows.length) return null;
    return { high: Math.max.apply(null, highs), low: Math.min.apply(null, lows) };
  }

  function quoteHasOutlier(quote) {
    return isLive(quote) && Array.isArray(quote.priceSeries)
      && quote.priceSeries.some(function (point) { return point.spike === true; });
  }

  function updateSummary() {
    const liveQuotes = Array.from(quoteBySymbol.values()).filter(isLive);
    document.getElementById("market-covered").textContent = liveQuotes.length + " / " + candidates.length;
    document.getElementById("market-gainers").textContent = liveQuotes.filter(function (quote) {
      return numeric(quote.changePct) > 0;
    }).length;
    document.getElementById("market-decliners").textContent = liveQuotes.filter(function (quote) {
      return numeric(quote.changePct) < 0;
    }).length;
    document.getElementById("market-outliers").textContent = liveQuotes.filter(quoteHasOutlier).length;

    const status = document.getElementById("market-live-status");
    const loaded = quoteBySymbol.size;
    const providers = Array.from(new Set(liveQuotes.map(function (quote) { return quote.source; }).filter(Boolean)));
    status.textContent = loaded === candidates.length
      ? liveQuotes.length + " of " + candidates.length + " live quotes"
      : "Loading " + loaded + " of " + candidates.length;
    if (loaded === candidates.length && providers.length) {
      status.title = "Live sources: " + providers.join(", ");
    }
    status.className = "badge " + (loaded === candidates.length
      ? (liveQuotes.length ? "badge-green" : "badge-amber")
      : "badge-muted");
  }

  function createCompanyCell(company, quote) {
    const cell = document.createElement("td");
    const wrap = document.createElement("div");
    wrap.className = "table-company";
    const mark = document.createElement("span");
    mark.className = "table-company-mark";
    mark.textContent = (quote && quote.symbol ? quote.symbol : company.symbol).slice(0, 2);
    const names = document.createElement("span");
    const name = document.createElement("a");
    name.className = "table-company-name";
    name.href = "/company.html?q=" + encodeURIComponent(quote && quote.symbol ? quote.symbol : company.symbol);
    name.textContent = isLive(quote) && quote.companyName ? quote.companyName : company.name;
    const sector = document.createElement("span");
    sector.className = "table-company-sector";
    sector.textContent = company.sector;
    names.append(name, sector);
    wrap.append(mark, names);
    cell.appendChild(wrap);
    return cell;
  }

  function createTextCell(value, className) {
    const cell = document.createElement("td");
    if (className) cell.className = className;
    cell.textContent = value;
    return cell;
  }

  function getRows() {
    let list = candidates.slice();
    const liveQuote = function (company) {
      const quote = quoteBySymbol.get(company.symbol);
      return isLive(quote) ? quote : null;
    };

    if (activeTab === "gainers") {
      list = list.filter(function (company) {
        const quote = liveQuote(company);
        return quote && numeric(quote.changePct) > 0;
      }).sort(function (a, b) {
        return numeric(liveQuote(b).changePct) - numeric(liveQuote(a).changePct);
      });
    } else if (activeTab === "losers") {
      list = list.filter(function (company) {
        const quote = liveQuote(company);
        return quote && numeric(quote.changePct) < 0;
      }).sort(function (a, b) {
        return numeric(liveQuote(a).changePct) - numeric(liveQuote(b).changePct);
      });
    } else if (activeTab === "highs" || activeTab === "lows") {
      list = list.filter(function (company) { return quoteRange(liveQuote(company)) !== null; });
      list.sort(function (a, b) {
        const quoteA = liveQuote(a);
        const quoteB = liveQuote(b);
        const rangeA = quoteRange(quoteA);
        const rangeB = quoteRange(quoteB);
        const positionA = (numeric(quoteA.latestPrice) - rangeA.low) / (rangeA.high - rangeA.low || 1);
        const positionB = (numeric(quoteB.latestPrice) - rangeB.low) / (rangeB.high - rangeB.low || 1);
        return activeTab === "highs" ? positionB - positionA : positionA - positionB;
      });
    } else if (activeTab === "spikes") {
      list = list.filter(function (company) { return quoteHasOutlier(liveQuote(company)); });
    }

    const term = filter.value.trim().toLowerCase();
    if (term) {
      list = list.filter(function (company) {
        const quote = quoteBySymbol.get(company.symbol);
        return (company.name + " " + company.symbol + " " + company.sector + " "
          + (quote && quote.companyName ? quote.companyName : "")).toLowerCase().includes(term);
      });
    }
    return list;
  }

  function drawRows() {
    rows.replaceChildren();
    const list = getRows();
    document.getElementById("market-table-kicker").textContent = tabLabels[activeTab][0];
    document.getElementById("market-table-title").textContent = tabLabels[activeTab][1];
    document.getElementById("market-count").textContent = list.length + " " + (list.length === 1 ? "listing" : "listings");

    list.forEach(function (company) {
      const quote = quoteBySymbol.get(company.symbol);
      const row = document.createElement("tr");
      row.appendChild(createCompanyCell(company, quote));
      row.appendChild(createTextCell(quote && quote.symbol ? quote.symbol : company.symbol));
      row.appendChild(createTextCell(quote && numeric(quote.latestPrice) !== null
        ? window.ScopeWing.formatINR(quote.latestPrice) : "N/A", "numeric"));

      const change = numeric(quote && quote.changePct);
      const changeCell = createTextCell(change === null ? "N/A" : (change > 0 ? "+" : "") + change.toFixed(2) + "%",
        "numeric" + (change === null ? "" : change < 0 ? " negative" : " positive"));
      row.appendChild(changeCell);

      const range = quoteRange(quote);
      row.appendChild(createTextCell(range
        ? window.ScopeWing.formatINR(range.low) + " – " + window.ScopeWing.formatINR(range.high)
        : "N/A", "numeric"));

      const outlierCount = isLive(quote) && Array.isArray(quote.priceSeries)
        ? quote.priceSeries.filter(function (point) { return point.spike === true; }).length : null;
      const activityCell = document.createElement("td");
      const activityBadge = document.createElement("span");
      activityBadge.className = "badge " + (outlierCount === null
        ? "badge-muted" : outlierCount > 0 ? "badge-amber" : "badge-green");
      activityBadge.textContent = outlierCount === null
        ? "Not assessed" : outlierCount + (outlierCount === 1 ? " outlier" : " outliers");
      activityCell.appendChild(activityBadge);
      row.appendChild(activityCell);

      const sourceCell = document.createElement("td");
      const sourceBadge = document.createElement("span");
      sourceBadge.className = "badge " + (isLive(quote) ? "badge-green"
        : quote ? "badge-amber" : "badge-muted");
      sourceBadge.textContent = isLive(quote) ? (quote.source || "Live market data")
        : quote ? "Preview fallback" : "Unavailable";
      sourceCell.appendChild(sourceBadge);
      row.appendChild(sourceCell);

      const action = document.createElement("td");
      const link = document.createElement("a");
      link.className = "table-action";
      link.href = "/company.html?q=" + encodeURIComponent(quote && quote.symbol ? quote.symbol : company.symbol);
      link.textContent = "Research →";
      action.appendChild(link);
      row.appendChild(action);
      rows.appendChild(row);
    });

    if (!list.length) {
      const row = document.createElement("tr");
      const cell = createTextCell(activeTab === "spikes"
        ? "No statistical outliers are available for this view."
        : "No matching listings are available for this view.");
      cell.colSpan = 8;
      cell.className = "market-empty";
      row.appendChild(cell);
      rows.appendChild(row);
    }
  }

  function drawSectors() {
    const sectors = [
      { name: "Banking & financials", symbols: ["HDFCBANK", "ICICIBANK"] },
      { name: "Information technology", symbols: ["INFY", "WIPRO"] },
      { name: "Metals", symbols: ["TATASTEEL"] },
      { name: "Energy & retail", symbols: ["RELIANCE"] }
    ];
    const root = document.getElementById("market-sectors");
    sectors.forEach(function (sector) {
      const card = document.createElement("article");
      card.className = "card sector-card";
      const title = document.createElement("h3");
      title.textContent = sector.name;
      const description = document.createElement("p");
      description.textContent = "Explore selected listed companies and review their source data.";
      const links = document.createElement("div");
      links.className = "sector-links";
      sector.symbols.forEach(function (symbol) {
        const company = candidates.find(function (candidate) { return candidate.symbol === symbol; });
        if (!company) return;
        const link = document.createElement("a");
        link.href = "/company.html?q=" + encodeURIComponent(company.symbol);
        link.textContent = company.name + " →";
        links.appendChild(link);
      });
      card.append(title, description, links);
      root.appendChild(card);
    });
  }

  async function loadQuotes() {
    const message = document.getElementById("market-data-message");
    for (let index = 0; index < candidates.length; index += 3) {
      const batch = candidates.slice(index, index + 3);
      await Promise.all(batch.map(async function (company) {
        try {
          const quote = await window.ScopeWing.api("/api/market/" + encodeURIComponent(company.symbol));
          quoteBySymbol.set(company.symbol, quote);
        } catch (error) {
          quoteBySymbol.set(company.symbol, null);
          message.textContent = "Some market quotes could not be loaded. Unavailable figures are shown as N/A.";
          message.classList.remove("hidden");
          console.warn("Could not load market quote for " + company.symbol + ".", error);
        }
        updateSummary();
        drawRows();
      }));
    }
    if (!message.classList.contains("hidden")) return;
    message.textContent = "Quote coverage is partial. Each row identifies its source; unavailable figures are not estimated.";
    if (Array.from(quoteBySymbol.values()).some(function (quote) { return !isLive(quote); })) {
      message.classList.remove("hidden");
    }
  }

  searchForm.addEventListener("submit", function (event) {
    event.preventDefault();
    const query = document.getElementById("company-search").value.trim();
    if (query.length >= 2) location.href = "/company.html?q=" + encodeURIComponent(query);
  });

  tabs.forEach(function (button) {
    button.addEventListener("click", function () {
      activeTab = button.dataset.marketTab;
      tabs.forEach(function (tab) {
        const active = tab === button;
        tab.classList.toggle("active", active);
        tab.setAttribute("aria-selected", String(active));
      });
      drawRows();
    });
  });
  filter.addEventListener("input", drawRows);

  drawSectors();
  drawRows();
  loadQuotes();
})();
