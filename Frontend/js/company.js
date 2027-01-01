(function () {
  "use strict";

  const data = window.ScopeWingData;
  const params = new URLSearchParams(location.search);
  const query = params.get("q") || "";
  const company = data.resolveCompany(query);
  const name = document.getElementById("company-name");
  const mark = document.getElementById("company-mark");
  const verify = document.getElementById("company-verification");
  const metrics = document.getElementById("company-metrics");
  const news = document.getElementById("company-news");
  const summary = document.getElementById("company-summary");
  let chartInstance = null;
  let selectedTimeframe = "1D";
  let pollTimer = null;
  let pollStartTimer = null;
  let pollInFlight = false;
  let chartRequestId = 0;

  function formatNumber(value, decimals) {
    const number = Number(value);
    return value == null || !Number.isFinite(number)
      ? "N/A"
      : number.toLocaleString("en-IN", { maximumFractionDigits: decimals == null ? 2 : decimals });
  }

  function addMetric(label, value) {
    const item = document.createElement("div");
    item.className = "live-metric";
    const title = document.createElement("span");
    title.textContent = label;
    const amount = document.createElement("strong");
    amount.textContent = value;
    item.append(title, amount);
    metrics.appendChild(item);
  }

  function setMarketStatus(title, note, badgeText, badgeClass) {
    document.getElementById("market-data-status").textContent = title;
    document.getElementById("market-data-note").textContent = note;
    const badge = document.getElementById("market-data-badge");
    badge.textContent = badgeText;
    badge.className = "badge " + badgeClass;
  }

  function updatePersonalizedLink(symbol) {
    const cta = document.getElementById("personalised-check-cta");
    const link = document.getElementById("personalised-check-link");
    if (!symbol) {
      cta.classList.add("hidden");
      return;
    }
    cta.classList.remove("hidden");
    const ticker = String(symbol).replace(/-(EQ|BE|BL|BZ)$/i, "");
    const destination = "/personalised-check.html?symbol=" + encodeURIComponent(ticker);
    link.href = window.ScopeWing.getToken()
      ? destination
      : "/login.html?returnUrl=" + encodeURIComponent(destination);
  }

  async function loadFundamentals(symbol, assetType) {
    if (assetType !== "EQUITY") return;
    try {
      const fundamentals = await window.ScopeWing.api("/api/market/" + encodeURIComponent(symbol) + "/fundamentals");
      addMetric("Market Cap",
        fundamentals.marketCapCr == null ? "N/A"
          : window.ScopeWing.formatINR(Number(fundamentals.marketCapCr) * 10000000, true));
      addMetric("P/E Ratio",
        fundamentals.peRatio == null ? "N/A" : formatNumber(fundamentals.peRatio, 2));
    } catch (_error) {
      addMetric("Market Cap", "N/A");
      addMetric("P/E Ratio", "N/A");
    }
  }

  function renderMetrics(quote) {
    metrics.replaceChildren();
    addMetric("Open", quote.open == null ? "N/A" : window.ScopeWing.formatINR(quote.open));
    addMetric("Day High", quote.dayHigh == null ? "N/A" : window.ScopeWing.formatINR(quote.dayHigh));
    addMetric("Day Low", quote.dayLow == null ? "N/A" : window.ScopeWing.formatINR(quote.dayLow));
    addMetric("Previous Close", quote.previousClose == null ? "N/A" : window.ScopeWing.formatINR(quote.previousClose));
    addMetric("Volume", formatNumber(quote.latestVolume, 0));
  }

  function updateLiveQuote(data) {
    if (data.latestPrice != null) {
      const formatted = window.ScopeWing.formatINR(data.latestPrice);
      document.getElementById("live-price").textContent = formatted;
      document.getElementById("company-price").textContent = formatted;
    }
    let changeValue = data.changePct == null || !Number.isFinite(Number(data.changePct))
      ? null : Number(data.changePct);
    if (changeValue == null && Number(data.previousClose) > 0 && data.latestPrice != null) {
      changeValue = (Number(data.latestPrice) - Number(data.previousClose))
        / Number(data.previousClose) * 100;
    }
    if (changeValue != null) {
      const label = (changeValue >= 0 ? "+" : "") + changeValue.toFixed(2) + "%";
      ["live-change", "company-change"].forEach(function (id) {
        const element = document.getElementById(id);
        element.textContent = label;
        element.classList.toggle("negative", changeValue < 0);
        element.classList.toggle("positive", changeValue >= 0);
      });
    }
  }

  function timeframeDescription(timeframe) {
    const intervalLabels = {
      "1m": "1-minute",
      "5m": "5-minute",
      "15m": "15-minute",
      "1H": "1-hour",
      "1D": "daily",
      "1W": "daily",
      "1Y": "daily"
    };
    return intervalLabels[timeframe] || "daily";
  }

  function displayCrosshair(candle) {
    const readout = document.getElementById("chart-ohlc-readout");
    if (!candle) {
      readout.textContent = "Move over the chart to inspect OHLC values.";
      return;
    }
    readout.textContent = "O " + formatNumber(candle.open) + "   H " + formatNumber(candle.high)
      + "   L " + formatNumber(candle.low) + "   C " + formatNumber(candle.close);
  }

  function marketClock() {
    const parts = new Intl.DateTimeFormat("en-IN", {
      timeZone: "Asia/Kolkata",
      weekday: "short",
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23"
    }).formatToParts(new Date()).reduce(function (result, part) {
      result[part.type] = part.value;
      return result;
    }, {});
    return {
      weekday: ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"].indexOf(parts.weekday),
      year: Number(parts.year),
      month: Number(parts.month),
      day: Number(parts.day),
      minutes: Number(parts.hour) * 60 + Number(parts.minute)
    };
  }

  function isNseMarketOpen() {
    const now = marketClock();
    return now.weekday >= 1 && now.weekday <= 5 && now.minutes >= 555 && now.minutes < 930;
  }

  function millisecondsUntilNextSession() {
    const now = marketClock();
    const today = new Date(Date.UTC(now.year, now.month - 1, now.day));
    for (let offset = 0; offset < 8; offset++) {
      const date = new Date(today.getTime() + offset * 86400000);
      const weekday = date.getUTCDay();
      if (weekday === 0 || weekday === 6) continue;
      if (offset === 0 && now.minutes >= 930) continue;
      const targetMinutes = 555;
      const deltaMinutes = offset === 0
        ? Math.max(1, targetMinutes - now.minutes)
        : offset * 1440 + targetMinutes - now.minutes;
      if (deltaMinutes > 0) return deltaMinutes * 60000;
    }
    return 86400000;
  }

  function clearChartPolling() {
    if (pollTimer) window.clearInterval(pollTimer);
    if (pollStartTimer) window.clearTimeout(pollStartTimer);
    pollTimer = null;
    pollStartTimer = null;
  }

  function startChartPolling() {
    clearChartPolling();
    if (!query) return;
    if (!isNseMarketOpen()) {
      pollStartTimer = window.setTimeout(startChartPolling, millisecondsUntilNextSession());
      return;
    }
    pollTimer = window.setInterval(async function () {
      if (!isNseMarketOpen()) {
        startChartPolling();
        return;
      }
      if (pollInFlight) return;
      pollInFlight = true;
      try {
        const endpoint = "/api/market/" + encodeURIComponent(company ? company.symbol : query)
          + "/candles?timeframe=" + encodeURIComponent(selectedTimeframe) + "&latestOnly=true";
        const requestTimeframe = selectedTimeframe;
        const response = await window.ScopeWing.api(endpoint);
        if (requestTimeframe !== selectedTimeframe) return;
        const candle = Array.isArray(response.candles)
          ? response.candles[response.candles.length - 1] : null;
        if (candle && chartInstance) chartInstance.update(candle);
        updateLiveQuote(response);
      } catch (_error) {
        document.getElementById("chart-live-label").textContent =
          "Live update temporarily unavailable; retrying";
      } finally {
        pollInFlight = false;
      }
    }, 7000);
  }

  async function loadChartData(resetView) {
    if (!query) return;
    const requestId = ++chartRequestId;
    clearChartPolling();
    const chartCard = document.getElementById("company-chart-card");
    chartCard.classList.remove("hidden");
    document.getElementById("chart-timeframe-subtitle").textContent =
      "Loading " + timeframeDescription(selectedTimeframe) + " OHLC candles from Angel One.";
    try {
      const endpoint = "/api/market/" + encodeURIComponent(company ? company.symbol : query)
        + "/candles?timeframe=" + encodeURIComponent(selectedTimeframe);
      const response = await window.ScopeWing.api(endpoint);
      if (requestId !== chartRequestId) return;
      const candles = Array.isArray(response.candles) ? response.candles : [];
      if (!chartInstance) {
        chartInstance = window.ScopeWingChart.create(
          document.getElementById("price-chart"), displayCrosshair);
      }
      if (resetView || !chartInstance.hasData) chartInstance.setData(candles);
      else if (candles.length) chartInstance.update(candles[candles.length - 1]);
      chartInstance.hasData = candles.length > 0;
      document.getElementById("chart-timeframe-subtitle").textContent =
        "Live " + timeframeDescription(selectedTimeframe) + " OHLC candles from Angel One"
        + (selectedTimeframe === "1W" ? " · last week" : selectedTimeframe === "1Y" ? " · last year" : "");
      document.getElementById("chart-live-label").textContent = "Angel One SmartAPI";
      updateLiveQuote(response);
      startChartPolling();
    } catch (_error) {
      if (requestId !== chartRequestId) return;
      document.getElementById("chart-live-label").textContent = "Chart data unavailable";
      document.getElementById("chart-timeframe-subtitle").textContent =
        "Angel One could not return " + timeframeDescription(selectedTimeframe) + " candle data.";
      if (resetView && chartInstance) chartInstance.setData([]);
      startChartPolling();
    }
  }

  async function loadLiveMarketData() {
    if (!query) return;
    const requestedSymbol = company ? company.symbol : query;
    try {
      const quote = await window.ScopeWing.api("/api/market/" + encodeURIComponent(requestedSymbol));
      if (quote.dataSource !== "LIVE_ANGEL_ONE") throw new Error("No live exchange quote was returned.");

      const displayCompany = {
        name: quote.companyName || (company ? company.name : query),
        symbol: quote.symbol || requestedSymbol,
        exchange: quote.exchange || (company ? company.exchange : ""),
        assetType: quote.assetType || "EQUITY"
      };
      document.title = displayCompany.name + " | ScopeWing";
      name.textContent = displayCompany.name;
      mark.textContent = displayCompany.symbol.slice(0, 3).toUpperCase();
      verify.textContent = displayCompany.exchange + " · " + displayCompany.assetType;
      verify.className = "badge badge-green";
      document.getElementById("company-meta").textContent =
        displayCompany.exchange + " · " + displayCompany.symbol + " · Live Market Data";

      const price = document.getElementById("live-price");
      price.textContent = quote.latestPrice == null ? "—" : window.ScopeWing.formatINR(quote.latestPrice);
      document.getElementById("company-price").textContent = price.textContent;
      document.getElementById("company-volume").textContent = "Volume " + formatNumber(quote.latestVolume, 0);
      const change = document.getElementById("live-change");
      const changeValue = quote.changePct == null ? null : Number(quote.changePct);
      change.textContent = changeValue == null ? "—" : (changeValue >= 0 ? "+" : "") + changeValue.toFixed(2) + "%";
      change.classList.toggle("negative", changeValue != null && changeValue < 0);
      change.classList.toggle("positive", changeValue != null && changeValue >= 0);
      const headerChange = document.getElementById("company-change");
      headerChange.textContent = change.textContent;
      headerChange.className = "quote-change " + (changeValue != null && changeValue < 0 ? "negative" : "positive");

      renderMetrics(quote);
      loadFundamentals(displayCompany.symbol, displayCompany.assetType);
      updatePersonalizedLink(displayCompany.symbol);

      document.getElementById("live-metrics-status").textContent =
        quote.cacheStatus === "STALE" ? "Cached quote" : "Live";
      document.getElementById("live-metrics-status").className =
        "badge " + (quote.cacheStatus === "STALE" ? "badge-amber" : "badge-green");
      setMarketStatus("Live market data",
        "Current price, session values and candle data from Angel One.",
        "Latest Market Data", "badge-green");
      updateLiveQuote(quote);

      summary.replaceChildren();
      ["Live quote and OHLC candles are from the exchange feed.",
        "Check official exchange disclosures before making investment decisions.",
        "Market Cap and P/E are shown only for equity instruments."].forEach(function (text) {
          const item = document.createElement("li");
          item.textContent = text;
          summary.appendChild(item);
        });
    } catch (_error) {
      setMarketStatus("Market data unavailable",
        "Live lookup failed. No estimated or sample values are shown.",
        "Data unavailable", "badge-muted");
      document.getElementById("live-metrics-status").textContent = "Unavailable";
      document.getElementById("live-metrics-status").className = "badge badge-muted";
      document.getElementById("company-chart-card").classList.add("hidden");
      metrics.replaceChildren();
      ["Open", "Day High", "Day Low", "Previous Close", "Volume"].forEach(function (label) {
        addMetric(label, "N/A");
      });
      document.getElementById("live-price").textContent = "—";
      document.getElementById("live-change").textContent = "—";
    }
  }

  function renderVerifiedNews(items) {
    news.replaceChildren();
    if (!Array.isArray(items) || !items.length) {
      const filingUrl = company && company.exchange === "BSE"
        ? "https://www.bseindia.com/corporates/ann.html"
        : "https://www.nseindia.com/companies-listing/corporate-filings-announcements";
      const row = document.createElement("article");
      row.className = "verified-news-empty";
      const copy = document.createElement("div");
      const title = document.createElement("h3");
      title.textContent = "No matching company-specific headlines found";
      const text = document.createElement("p");
      text.textContent = "General verified market reporting is shown only when available. You can also check official exchange filings.";
      copy.append(title, text);
      const link = document.createElement("a");
      link.href = filingUrl;
      link.target = "_blank";
      link.rel = "noopener noreferrer";
      link.className = "card-link";
      link.textContent = "Official filings →";
      row.append(copy, link);
      news.appendChild(row);
      return;
    }
    items.slice(0, 5).forEach(function (item) {
      if (!item.verified || !/^https?:\/\//i.test(item.url || "")) return;
      const row = document.createElement("article");
      row.className = "verified-news-row";
      const copy = document.createElement("div");
      const title = document.createElement("h3");
      title.textContent = item.title;
      const meta = document.createElement("div");
      meta.className = "verified-news-meta";
      const badge = document.createElement("span");
      badge.className = "badge badge-green";
      badge.textContent = "Verified Source";
      const publisher = document.createElement("strong");
      publisher.textContent = item.source || item.sourceName;
      const date = document.createElement("time");
      date.textContent = item.publishedAt
        ? new Date(item.publishedAt).toLocaleString("en-IN", { dateStyle: "medium", timeStyle: "short" })
        : "Recent";
      meta.append(badge, publisher, date);
      copy.append(title, meta);
      const link = document.createElement("a");
      link.className = "card-link";
      link.href = item.url;
      link.target = "_blank";
      link.rel = "noopener noreferrer";
      link.textContent = "Read Article →";
      row.append(copy, link);
      news.appendChild(row);
    });
  }

  async function loadCompanyNews() {
    if (!query) return;
    try {
      const result = await window.ScopeWing.api("/api/news/company?company=" + encodeURIComponent(query));
      renderVerifiedNews(result.items);
    } catch (_error) {
      renderVerifiedNews([]);
    }
  }

  document.querySelectorAll("#chart-timeframes button").forEach(function (button) {
    button.addEventListener("click", function () {
      selectedTimeframe = button.dataset.period;
      document.querySelectorAll("#chart-timeframes button").forEach(function (item) {
        item.classList.toggle("active", item === button);
      });
      loadChartData(true);
    });
  });

  if (!company && query) {
    name.textContent = "Checking listing for " + query;
    mark.textContent = query.slice(0, 3).toUpperCase();
  } else if (!company) {
    name.textContent = "Choose a company";
  } else {
    name.textContent = company.name;
    mark.textContent = company.symbol.slice(0, 3).toUpperCase();
  }

  renderMetrics({});
  updatePersonalizedLink(company ? company.symbol : query);
  loadLiveMarketData().then(function () { loadChartData(true); });
  loadCompanyNews();
  window.addEventListener("beforeunload", function () {
    chartRequestId++;
    clearChartPolling();
    if (chartInstance) chartInstance.destroy();
  });
})();
