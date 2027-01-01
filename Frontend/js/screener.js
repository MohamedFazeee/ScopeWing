(function () {
  "use strict";

  const queryInput = document.getElementById("screener-query");
  const suggestions = document.getElementById("query-suggestions");
  const message = document.getElementById("screener-message");
  const resultsBody = document.getElementById("screener-results");
  const sortState = { field: "marketCapCr", direction: -1 };
  let currentResults = [];

  const metrics = [
    { field: "market_cap_cr", title: "Market Cap", description: "Market capitalization in crore rupees.", unit: "Cr" },
    { field: "pe_ratio", title: "P/E Ratio", description: "Price-to-earnings ratio.", unit: "x" },
    { field: "pb_ratio", title: "P/B Ratio", description: "Price-to-book ratio.", unit: "x" },
    { field: "roe", title: "ROE", description: "Return on equity.", unit: "%" },
    { field: "roce", title: "ROCE", description: "Return on capital employed.", unit: "%" },
    { field: "debt_to_equity", title: "Debt / Equity", description: "Total debt relative to equity.", unit: "x" },
    { field: "dividend_yield", title: "Dividend Yield", description: "Annual dividend yield.", unit: "%" },
    { field: "promoter_holding", title: "Promoter Holding", description: "Promoter ownership percentage.", unit: "%" },
    { field: "promoter_pledging", title: "Promoter Pledging", description: "Promoter shares pledged percentage.", unit: "%" },
    { field: "profit_growth_3y", title: "3Y Profit Growth", description: "Three-year profit growth.", unit: "%" },
    { field: "sales_growth_3y", title: "3Y Sales Growth", description: "Three-year sales growth.", unit: "%" }
  ];

  function showMessage(text, isError) {
    message.textContent = text;
    message.classList.toggle("hidden", !text);
    message.classList.toggle("error", Boolean(isError));
    message.classList.toggle("success", Boolean(text) && !isError);
  }

  function hideSuggestions() {
    suggestions.classList.add("hidden");
    suggestions.replaceChildren();
  }

  function currentFieldPrefix() {
    const caret = queryInput.selectionStart;
    const prefix = queryInput.value.slice(0, caret);
    const segment = prefix.split(/\bAND\b/i).pop();
    const match = segment.match(/^\s*([a-z][a-z0-9_]*)?\s*$/i);
    return { prefix: prefix, partial: match ? (match[1] || "").toLowerCase() : null };
  }

  function showSuggestions() {
    const context = currentFieldPrefix();
    if (context.partial == null) {
      hideSuggestions();
      return;
    }
    const matches = metrics.filter(function (metric) {
      return !context.partial || metric.field.indexOf(context.partial) === 0;
    });
    if (!matches.length) {
      hideSuggestions();
      return;
    }

    suggestions.replaceChildren();
    matches.forEach(function (metric) {
      const option = document.createElement("button");
      option.type = "button";
      option.className = "metric-suggestion";
      option.setAttribute("role", "option");
      const heading = document.createElement("span");
      heading.className = "metric-suggestion-heading";
      const label = document.createElement("strong");
      label.textContent = metric.title;
      const field = document.createElement("code");
      field.textContent = metric.field;
      const unit = document.createElement("span");
      unit.className = "metric-suggestion-unit";
      unit.textContent = metric.unit;
      heading.append(label, field, unit);
      const description = document.createElement("small");
      description.textContent = metric.description;
      option.append(heading, description);
      option.addEventListener("click", function () {
        const caret = queryInput.selectionStart;
        const suffix = queryInput.value.slice(caret);
        const before = context.prefix.slice(0, context.prefix.length - context.partial.length);
        const inserted = metric.field + " ";
        queryInput.value = before + inserted + suffix;
        const nextCaret = before.length + inserted.length;
        queryInput.focus();
        queryInput.setSelectionRange(nextCaret, nextCaret);
        hideSuggestions();
      });
      suggestions.appendChild(option);
    });
    suggestions.classList.remove("hidden");
  }

  function setEmptyResults(text) {
    resultsBody.replaceChildren();
    const row = document.createElement("tr");
    const cell = document.createElement("td");
    cell.colSpan = 8;
    cell.className = "market-empty";
    cell.textContent = text;
    row.appendChild(cell);
    resultsBody.appendChild(row);
  }

  function formatMetric(value, options) {
    if (value == null || value === "") return "—";
    const number = Number(value);
    if (!Number.isFinite(number)) return "—";
    return new Intl.NumberFormat("en-IN", {
      minimumFractionDigits: 0,
      maximumFractionDigits: options && options.decimals != null ? options.decimals : 2
    }).format(number);
  }

  function cell(text, numeric) {
    const td = document.createElement("td");
    td.textContent = text;
    if (numeric) td.className = "numeric";
    return td;
  }

  function renderResults() {
    const results = currentResults.slice().sort(function (left, right) {
      const a = left[sortState.field];
      const b = right[sortState.field];
      if (a == null && b == null) return 0;
      if (a == null) return 1;
      if (b == null) return -1;
      if (typeof a === "string" || typeof b === "string") {
        return String(a).localeCompare(String(b), "en", { sensitivity: "base" }) * sortState.direction;
      }
      return (Number(a) - Number(b)) * sortState.direction;
    });

    if (!results.length) {
      setEmptyResults("No companies match this screen in the available fundamentals dataset.");
      return;
    }

    resultsBody.replaceChildren();
    results.forEach(function (result) {
      const row = document.createElement("tr");
      const nameCell = document.createElement("td");
      const companyLink = document.createElement("a");
      companyLink.className = "screener-company-link";
      companyLink.href = "/company.html?q=" + encodeURIComponent(result.symbol);
      companyLink.textContent = result.companyName;
      const symbol = document.createElement("small");
      symbol.textContent = result.symbol;
      nameCell.append(companyLink, symbol);
      row.append(
        nameCell,
        cell(result.sector || "—", false),
        cell(result.latestPrice == null ? "—" : window.ScopeWing.formatINR(result.latestPrice), true),
        cell(formatMetric(result.marketCapCr), true),
        cell(formatMetric(result.peRatio), true),
        cell(formatMetric(result.roe), true),
        cell(formatMetric(result.debtToEquity), true),
        cell(formatMetric(result.dividendYield), true)
      );
      resultsBody.appendChild(row);
    });
  }

  async function runQuery(queryText) {
    const query = String(queryText == null ? queryInput.value : queryText).trim();
    if (!query) {
      showMessage("Enter one or more conditions to run a screen.", true);
      queryInput.focus();
      return;
    }
    queryInput.value = query;
    hideSuggestions();
    showMessage("Searching available company fundamentals…", false);
    document.getElementById("run-screen").disabled = true;
    try {
      const response = await window.ScopeWing.api("/api/screener/run", {
        method: "POST",
        body: { query: query }
      });
      currentResults = Array.isArray(response.results) ? response.results : [];
      renderResults();
      document.getElementById("results-count").textContent =
        currentResults.length + (currentResults.length === 1 ? " company" : " companies");
      const notes = [];
      if (response.truncated) notes.push("Showing the first 100 matches.");
      if (currentResults.length && !response.livePricesAvailable) {
        notes.push("Live Angel One LTP is currently unavailable; fundamental matches are still shown.");
      }
      document.getElementById("results-note").textContent = notes.join(" ");
      showMessage(currentResults.length
        ? "Screen completed using stock_fundamentals data."
        : "Screen completed; no matching rows are currently available.", false);
    } catch (error) {
      currentResults = [];
      setEmptyResults("Could not run this screen.");
      document.getElementById("results-count").textContent = "Screen unavailable";
      document.getElementById("results-note").textContent = "";
      showMessage(error.message, true);
    } finally {
      document.getElementById("run-screen").disabled = false;
    }
  }

  function renderPresets(presets) {
    const container = document.getElementById("screener-presets");
    container.replaceChildren();
    presets.forEach(function (preset) {
      const card = document.createElement("article");
      card.className = "card screener-preset-card";
      const title = document.createElement("h3");
      title.textContent = preset.name;
      const description = document.createElement("p");
      description.textContent = preset.description;
      const query = document.createElement("code");
      query.textContent = preset.query;
      const button = document.createElement("button");
      button.type = "button";
      button.className = "inline-link";
      button.textContent = "Run this screen →";
      button.addEventListener("click", function () { runQuery(preset.query); });
      card.append(title, description, query, button);
      container.appendChild(card);
    });
  }

  function savedScreensMessage(text) {
    const container = document.getElementById("saved-screens");
    container.replaceChildren();
    const paragraph = document.createElement("p");
    paragraph.className = "small-muted";
    paragraph.textContent = text;
    container.appendChild(paragraph);
  }

  async function loadSavedScreens() {
    const container = document.getElementById("saved-screens");
    if (!window.ScopeWing.getToken()) {
      savedScreensMessage("Log in to save and reuse your screens.");
      const link = document.createElement("a");
      link.className = "card-link";
      link.href = "/login.html?returnUrl=" + encodeURIComponent("/screener.html");
      link.textContent = "Log in →";
      container.appendChild(link);
      return;
    }

    try {
      const screens = await window.ScopeWing.api("/api/screener/saved");
      container.replaceChildren();
      if (!screens.length) {
        savedScreensMessage("Your saved screens will appear here.");
        return;
      }
      screens.forEach(function (screen) {
        const row = document.createElement("article");
        row.className = "saved-screen-row";
        const detail = document.createElement("div");
        const title = document.createElement("strong");
        title.textContent = screen.name;
        const query = document.createElement("code");
        query.textContent = screen.queryText;
        detail.append(title, query);
        const actions = document.createElement("div");
        actions.className = "saved-screen-actions";
        const runButton = document.createElement("button");
        runButton.type = "button";
        runButton.className = "button button-outline";
        runButton.textContent = "Run";
        runButton.addEventListener("click", function () { runQuery(screen.queryText); });
        const deleteButton = document.createElement("button");
        deleteButton.type = "button";
        deleteButton.className = "text-button";
        deleteButton.textContent = "Delete";
        deleteButton.addEventListener("click", async function () {
          deleteButton.disabled = true;
          try {
            await window.ScopeWing.api("/api/screener/saved/" + encodeURIComponent(screen.id), {
              method: "DELETE"
            });
            await loadSavedScreens();
          } catch (error) {
            showMessage(error.message, true);
            deleteButton.disabled = false;
          }
        });
        actions.append(runButton, deleteButton);
        row.append(detail, actions);
        container.appendChild(row);
      });
    } catch (error) {
      savedScreensMessage(error.message || "Saved screens could not be loaded.");
    }
  }

  document.getElementById("run-screen").addEventListener("click", function () {
    runQuery(queryInput.value);
  });
  queryInput.addEventListener("input", showSuggestions);
  queryInput.addEventListener("focus", showSuggestions);
  queryInput.addEventListener("keydown", function (event) {
    if (event.key === "Escape") hideSuggestions();
    if ((event.ctrlKey || event.metaKey) && event.key === "Enter") runQuery(queryInput.value);
  });
  document.addEventListener("click", function (event) {
    if (!suggestions.contains(event.target) && event.target !== queryInput) hideSuggestions();
  });

  document.getElementById("save-screen").addEventListener("click", function () {
    if (!window.ScopeWing.getToken()) return;
    document.getElementById("save-screen-form").classList.remove("hidden");
    document.getElementById("saved-screen-name").focus();
  });
  document.getElementById("cancel-save-screen").addEventListener("click", function () {
    document.getElementById("save-screen-form").classList.add("hidden");
  });
  document.getElementById("save-screen-form").addEventListener("submit", async function (event) {
    event.preventDefault();
    const name = document.getElementById("saved-screen-name").value.trim();
    const queryText = queryInput.value.trim();
    try {
      await window.ScopeWing.api("/api/screener/saved", {
        method: "POST",
        body: { name: name, queryText: queryText }
      });
      document.getElementById("save-screen-form").classList.add("hidden");
      document.getElementById("saved-screen-name").value = "";
      showMessage("Screen saved.", false);
      await loadSavedScreens();
    } catch (error) {
      showMessage(error.message, true);
    }
  });

  document.querySelectorAll("[data-sort]").forEach(function (button) {
    button.addEventListener("click", function () {
      const field = button.dataset.sort;
      sortState.direction = sortState.field === field ? -sortState.direction : 1;
      sortState.field = field;
      renderResults();
    });
  });

  document.getElementById("save-screen").classList.toggle("hidden", !window.ScopeWing.getToken());
  window.ScopeWing.api("/api/screener/presets")
    .then(renderPresets)
    .catch(function () {
      document.getElementById("screener-presets").textContent = "Pre-built screens are temporarily unavailable.";
    });
  loadSavedScreens();
})();
