(function () {
  "use strict";

  const form = document.getElementById("compare-search-form");
  const input = document.getElementById("compare-search");
  const suggestions = document.getElementById("compare-suggestions");
  const message = document.getElementById("compare-message");
  const selectedRoot = document.getElementById("compare-selected");
  const header = document.getElementById("compare-head");
  const body = document.getElementById("compare-body");
  const selected = new Map();
  let lastMatches = [];
  let debounceTimer = null;
  let requestNumber = 0;
  let adding = false;

  const metrics = [
    { label: "Price", value: function (quote) { return quote.latestPrice; }, format: formatPrice },
    { label: "Market Cap", value: function (quote) { return quote.fundamentals && quote.fundamentals.marketCap; }, format: formatMarketCap },
    { label: "P/E Ratio", value: function (quote) { return quote.fundamentals && quote.fundamentals.peRatio; }, format: function (value) { return formatNumber(value, 2); } },
    { label: "P/B Ratio", value: function (quote) { return quote.fundamentals && quote.fundamentals.pbRatio; }, format: function (value) { return formatNumber(value, 2); } },
    { label: "ROE", value: function (quote) { return quote.fundamentals && quote.fundamentals.roePct; }, format: function (value) { return formatNumber(value, 2, "%"); } },
    { label: "Debt / Equity", value: function (quote) { return quote.fundamentals && quote.fundamentals.debtToEquity; }, format: function (value) { return formatNumber(value, 2); } }
  ];

  function formatNumber(value, decimals, suffix) {
    const number = Number(value);
    if (value == null || !Number.isFinite(number)) return "N/A";
    return number.toLocaleString("en-IN", {
      minimumFractionDigits: decimals,
      maximumFractionDigits: decimals
    }) + (suffix || "");
  }

  function formatPrice(value) {
    const number = Number(value);
    return value == null || !Number.isFinite(number) ? "N/A" : window.ScopeWing.formatINR(number);
  }

  function formatMarketCap(value) {
    const number = Number(value);
    if (value == null || !Number.isFinite(number)) return "N/A";
    return "₹" + (number / 10000000).toLocaleString("en-IN", { maximumFractionDigits: 2 }) + " Cr";
  }

  function showMessage(text, success) {
    message.textContent = text;
    message.classList.toggle("success", Boolean(success));
    message.classList.remove("hidden");
  }

  function closeSuggestions() {
    suggestions.replaceChildren();
    suggestions.classList.add("hidden");
    lastMatches = [];
    input.setAttribute("aria-expanded", "false");
  }

  function showSuggestionStatus(text) {
    suggestions.replaceChildren();
    const status = document.createElement("div");
    status.className = "suggestion-status";
    status.textContent = text;
    suggestions.appendChild(status);
    suggestions.classList.remove("hidden");
    input.setAttribute("aria-expanded", "true");
  }

  function renderSuggestions(matches) {
    suggestions.replaceChildren();
    lastMatches = matches;
    if (!matches.length) {
      showSuggestionStatus("No matching NSE/BSE listings, indices, futures, or commodities found.");
      return;
    }
    matches.forEach(function (match) {
      const option = document.createElement("button");
      option.type = "button";
      option.className = "compare-suggestion";
      option.setAttribute("role", "option");
      const name = document.createElement("span");
      name.className = "compare-suggestion-name";
      name.textContent = match.companyName;
      const detail = document.createElement("small");
      detail.textContent = match.symbol + " · " + match.exchange;
      const assetType = String(match.assetType || "EQUITY").toUpperCase();
      const badge = document.createElement("span");
      const taggedType = ["ETF", "INDEX", "FUT", "MCX", "COMMODITY"].includes(assetType);
      badge.className = "suggestion-badge suggestion-badge--"
        + (taggedType ? assetType.toLowerCase() : "exchange");
      badge.textContent = taggedType ? assetType : match.exchange;
      option.append(name, badge, detail);
      option.addEventListener("click", function () { addCompany(match); });
      suggestions.appendChild(option);
    });
    suggestions.classList.remove("hidden");
    input.setAttribute("aria-expanded", "true");
  }

  async function searchCompanies(query, currentRequest) {
    try {
      const results = await window.ScopeWing.api("/api/companies/search?q=" + encodeURIComponent(query));
      if (currentRequest !== requestNumber || input.value.trim() !== query) return results;
      renderSuggestions(Array.isArray(results) ? results : []);
      return results;
    } catch (error) {
      if (currentRequest === requestNumber) {
        showSuggestionStatus("Search is unavailable: " + error.message);
      }
      return [];
    }
  }

  function companyLabel(company) {
    return company.companyName + " · " + company.symbol;
  }

  function createSelectedChip(company) {
    const chip = document.createElement("div");
    chip.className = "compare-chip";
    const details = document.createElement("span");
    details.className = "compare-chip-details";
    const name = document.createElement("strong");
    name.textContent = company.companyName;
    const symbol = document.createElement("small");
    symbol.textContent = company.symbol + " · " + company.exchange;
    const status = document.createElement("small");
    status.className = "compare-chip-source";
    status.textContent = company.loading ? "Loading quote…" : company.error
      ? "Quote unavailable" : company.quote && isLive(company.quote)
        ? (company.quote.source || "Live market data") : "Preview fallback";
    details.append(name, symbol, status);
    chip.appendChild(details);

    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "compare-remove";
    remove.setAttribute("aria-label", "Remove " + company.companyName + " from comparison");
    remove.textContent = "×";
    remove.addEventListener("click", function () {
      selected.delete(company.symbol);
      renderComparison();
    });
    chip.appendChild(remove);
    return chip;
  }

  function metricValue(company, metric) {
    if (company.loading || company.error || !company.quote || !isLive(company.quote)) {
      return "N/A";
    }

    function isLive(quote) {
      return quote && ["LIVE_YAHOO", "LIVE_ANGEL_ONE"].includes(quote.dataSource);
    }
    const assetType = String(company.quote.assetType || "").toUpperCase();
    if (assetType === "INDEX") {
      return "Not applicable for index";
    }
    if (["FUT", "MCX", "COMMODITY"].includes(assetType)) {
      return "Not applicable for commodity/future";
    }
    if (assetType === "ETF"
        && ["Market Cap", "P/B Ratio", "ROE", "Debt / Equity"].includes(metric.label)) {
      return "Not applicable for ETFs";
    }
    const value = metric.value(company.quote);
    return metric.format(value);
  }

  function renderComparison() {
    const companies = Array.from(selected.values());
    selectedRoot.replaceChildren();
    companies.forEach(function (company) { selectedRoot.appendChild(createSelectedChip(company)); });
    document.getElementById("compare-count").textContent = companies.length + " of 3 selected";

    header.replaceChildren();
    const headerRow = document.createElement("tr");
    const metricHeader = document.createElement("th");
    metricHeader.scope = "col";
    metricHeader.textContent = "Metric";
    headerRow.appendChild(metricHeader);
    companies.forEach(function (company) {
      const cell = document.createElement("th");
      cell.scope = "col";
      const link = document.createElement("a");
      link.href = "/company.html?q=" + encodeURIComponent(company.symbol);
      link.textContent = company.companyName;
      link.className = "compare-company-link";
      const symbol = document.createElement("span");
      symbol.className = "compare-company-symbol";
      symbol.textContent = company.symbol;
      cell.append(link, symbol);
      headerRow.appendChild(cell);
    });
    header.appendChild(headerRow);

    body.replaceChildren();
    if (companies.length < 2) {
      const row = document.createElement("tr");
      const cell = document.createElement("td");
      cell.colSpan = Math.max(2, companies.length + 1);
      cell.className = "compare-empty";
      cell.textContent = companies.length
        ? "Add one more company to compare values side by side."
        : "Add two companies to begin a side-by-side comparison.";
      row.appendChild(cell);
      body.appendChild(row);
      return;
    }

    metrics.forEach(function (metric) {
      const row = document.createElement("tr");
      const label = document.createElement("th");
      label.scope = "row";
      label.textContent = metric.label;
      row.appendChild(label);
      companies.forEach(function (company) {
        const cell = document.createElement("td");
        const value = metricValue(company, metric);
        cell.textContent = value;
        if (value === "N/A" || value.startsWith("Not applicable")) cell.className = "metric-na";
        row.appendChild(cell);
      });
      body.appendChild(row);
    });
  }

  async function addCompany(match) {
    if (!match || adding) return;
    const symbol = String(match.symbol || "").toUpperCase();
    if (selected.has(symbol)) {
      showMessage(match.companyName + " is already in this comparison.", false);
      closeSuggestions();
      return;
    }
    if (selected.size >= 3) {
      showMessage("A comparison can contain up to three companies. Remove one before adding another.", false);
      return;
    }

    const company = {
      symbol: symbol,
      companyName: match.companyName,
      exchange: match.exchange,
      loading: true,
      quote: null,
      error: null
    };
    selected.set(symbol, company);
    renderComparison();
    closeSuggestions();
    input.value = "";
    message.classList.add("hidden");
    adding = true;
    form.querySelector("button[type=submit]").disabled = true;

    try {
      company.quote = await window.ScopeWing.api("/api/market/" + encodeURIComponent(symbol));
    } catch (error) {
      company.error = error.message;
      showMessage("Could not load a quote for " + company.companyName + ": " + error.message, false);
    } finally {
      company.loading = false;
      adding = false;
      form.querySelector("button[type=submit]").disabled = false;
      renderComparison();
    }
  }

  input.addEventListener("input", function () {
    window.clearTimeout(debounceTimer);
    const query = input.value.trim();
    const currentRequest = ++requestNumber;
    if (query.length < 2) {
      closeSuggestions();
      return;
    }
    debounceTimer = window.setTimeout(function () {
      searchCompanies(query, currentRequest);
    }, 250);
  });

  input.addEventListener("keydown", function (event) {
    if (event.key === "Escape") closeSuggestions();
  });

  document.addEventListener("pointerdown", function (event) {
    if (!form.contains(event.target)) closeSuggestions();
  });

  form.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (selected.size >= 3) {
      showMessage("A comparison can contain up to three companies.", false);
      return;
    }
    const query = input.value.trim();
    if (query.length < 2) return;
    let matches = lastMatches;
    if (!matches.length || !matches.some(function (match) {
      return match.companyName.toLowerCase().includes(query.toLowerCase())
        || match.symbol.toLowerCase().includes(query.toLowerCase());
    })) {
      const currentRequest = ++requestNumber;
      matches = await searchCompanies(query, currentRequest);
    }
    if (matches.length) {
      const exactMatch = matches.find(function (match) {
        return match.symbol.toLowerCase() === query.toLowerCase()
          || match.companyName.toLowerCase() === query.toLowerCase();
      });
      await addCompany(exactMatch || matches[0]);
    } else if (message.classList.contains("hidden")) {
      showMessage("No matching NSE/BSE company was found.", false);
    }
  });

  renderComparison();
})();
