(function () {
  "use strict";

  const companies = [
    { name: "Reliance Industries", symbol: "RELIANCE", exchange: "NSE", sector: "Energy & Retail", price: 1284.5, change: 1.24, pe: 24.8, pb: 2.3, roe: 9.4, debt: 0.42, cap: 1735000, low: 1189, high: 1640, score: 76, volume: "1.8M", spike: false },
    { name: "Tata Steel", symbol: "TATASTEEL", exchange: "NSE", sector: "Metals", price: 151.35, change: -0.82, pe: 18.6, pb: 1.7, roe: 8.2, debt: 0.91, cap: 188400, low: 128, high: 184, score: 64, volume: "9.2M", spike: true },
    { name: "HDFC Bank", symbol: "HDFCBANK", exchange: "NSE", sector: "Banking", price: 1748.2, change: 0.46, pe: 19.7, pb: 2.8, roe: 14.1, debt: 0, cap: 1330000, low: 1420, high: 1880, score: 82, volume: "4.1M", spike: false },
    { name: "Infosys", symbol: "INFY", exchange: "NSE", sector: "Information Technology", price: 1432.8, change: 1.87, pe: 22.1, pb: 6.1, roe: 29.8, debt: 0.08, cap: 594000, low: 1260, high: 1740, score: 79, volume: "2.7M", spike: false },
    { name: "ICICI Bank", symbol: "ICICIBANK", exchange: "NSE", sector: "Banking", price: 1217.4, change: 0.93, pe: 18.3, pb: 3.2, roe: 17.4, debt: 0, cap: 856000, low: 985, high: 1360, score: 84, volume: "3.6M", spike: false },
    { name: "Wipro", symbol: "WIPRO", exchange: "NSE", sector: "Information Technology", price: 286.15, change: -1.24, pe: 20.2, pb: 2.8, roe: 14.7, debt: 0.16, cap: 299000, low: 225, high: 325, score: 68, volume: "6.2M", spike: true },
    { name: "ITC", symbol: "ITC", exchange: "NSE", sector: "Consumer Goods", price: 421.8, change: -0.38, pe: 25.6, pb: 7.1, roe: 28.5, debt: 0.01, cap: 528000, low: 390, high: 499, score: 78, volume: "5.4M", spike: false },
    { name: "Larsen & Toubro", symbol: "LT", exchange: "NSE", sector: "Infrastructure", price: 3462.6, change: 2.16, pe: 31.4, pb: 5.2, roe: 16.9, debt: 1.15, cap: 476000, low: 2860, high: 3910, score: 73, volume: "1.3M", spike: false },
    { name: "SynthAlpha Demo Industries", symbol: "SYNTHALPHA", exchange: "NSE", sector: "Industrials · synthetic", price: 248.6, change: 1.1, pe: 16.8, pb: 2.2, roe: 12.6, debt: 0.62, cap: 18400, low: 198, high: 274, score: 71, volume: "84K", spike: true, syntheticIdentity: true },
    { name: "SynthBeta Demo Motors", symbol: "SYNTHBETA", exchange: "BSE", sector: "Automotive · synthetic", price: 126.3, change: -1.4, pe: 22.4, pb: 1.8, roe: 8.1, debt: 1.2, cap: 7300, low: 104, high: 159, score: 58, volume: "39K", spike: true, syntheticIdentity: true },
    { name: "SynthGamma Demo Technologies", symbol: "SYNTHGAMMA", exchange: "NSE", sector: "Technology · synthetic", price: 517.2, change: 0.7, pe: 28.1, pb: 6.4, roe: 22.4, debt: 0.12, cap: 24600, low: 412, high: 585, score: 77, volume: "31K", spike: false, syntheticIdentity: true },
    { name: "SynthNoFund Demo Corporation", symbol: "SYNTHNOFUND", exchange: "NSE", sector: "Industrials · synthetic", price: 83.7, change: -0.5, pe: 0, pb: 0, roe: 0, debt: 0, cap: 1700, low: 66, high: 96, score: 0, volume: "12K", spike: false, syntheticIdentity: true }
  ];

  function resolveCompany(query) {
    const normalized = String(query || "").trim().toLowerCase();
    return companies.find(function (company) {
      return company.name.toLowerCase() === normalized || company.symbol.toLowerCase() === normalized;
    }) || null;
  }

  window.ScopeWingData = { companies: companies, resolveCompany: resolveCompany };
})();
