(function () {
  "use strict";

  const companies = [
    { name: "Reliance Industries", symbol: "RELIANCE", exchange: "NSE", sector: "Energy & Retail" },
    { name: "Tata Steel", symbol: "TATASTEEL", exchange: "NSE", sector: "Metals" },
    { name: "HDFC Bank", symbol: "HDFCBANK", exchange: "NSE", sector: "Banking" },
    { name: "Infosys", symbol: "INFY", exchange: "NSE", sector: "Information Technology" },
    { name: "ICICI Bank", symbol: "ICICIBANK", exchange: "NSE", sector: "Banking" },
    { name: "Wipro", symbol: "WIPRO", exchange: "NSE", sector: "Information Technology" },
    { name: "ITC", symbol: "ITC", exchange: "NSE", sector: "Consumer Goods" },
    { name: "Larsen & Toubro", symbol: "LT", exchange: "NSE", sector: "Infrastructure" }
  ];

  function resolveCompany(query) {
    const normalized = String(query || "").trim().toLowerCase();
    return companies.find(function (company) {
      return company.name.toLowerCase() === normalized || company.symbol.toLowerCase() === normalized;
    }) || null;
  }

  window.ScopeWingData = { companies: companies, resolveCompany: resolveCompany };
})();
