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
  let chartCompany = null;
  let chartPriceSeries = [];
  let chartDataSource = null;
  let selectedPeriod = "1M";
  let pollTimer = null;

  function formatNumber(value, decimals) {
    const number = Number(value);
    return value == null || !Number.isFinite(number)
      ? "N/A"
      : number.toLocaleString("en-IN", { maximumFractionDigits: decimals || 2 });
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

  function drawChart() {
    if (chartCompany && chartPriceSeries.length) {
      document.getElementById("company-chart-card").classList.remove("hidden");
      window.ScopeWingChart.draw(document.getElementById("price-chart"),
        chartCompany, chartPriceSeries, chartDataSource, selectedPeriod);
    }
  }

  async function loadLiveMarketData(initial) {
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
      await loadFundamentals(displayCompany.symbol, displayCompany.assetType);
      updatePersonalizedLink(displayCompany.symbol);

      chartCompany = displayCompany;
      chartPriceSeries = Array.isArray(quote.priceSeries) ? quote.priceSeries : [];
      chartDataSource = quote.dataSource;
      document.getElementById("live-metrics-status").textContent =
        quote.cacheStatus === "STALE" ? "Cached quote" : "Live";
      document.getElementById("live-metrics-status").className =
        "badge " + (quote.cacheStatus === "STALE" ? "badge-amber" : "badge-green");
      document.getElementById("chart-live-label").textContent =
        quote.cacheStatus === "STALE" ? "Latest available candle data" : "Live candle data";
      setMarketStatus("Live market data",
        "Current price, session values and daily candles from Angel One.",
        "Latest Market Data", "badge-green");
      drawChart();

      summary.replaceChildren();
      ["Live quote and OHLC candles are from the exchange feed.",
        "Check official exchange disclosures before making investment decisions.",
        "Market Cap and P/E are shown only for equity instruments."].forEach(function (text) {
          const item = document.createElement("li");
          item.textContent = text;
          summary.appendChild(item);
        });
    } catch (error) {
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
      selectedPeriod = button.dataset.period;
      document.querySelectorAll("#chart-timeframes button").forEach(function (item) {
        item.classList.toggle("active", item === button);
      });
      drawChart();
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
  loadLiveMarketData(true);
  loadCompanyNews();
  pollTimer = window.setInterval(function () { loadLiveMarketData(false); }, 60000);
  window.addEventListener("resize", drawChart);
})();
