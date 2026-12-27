(function () {
  "use strict";

  function draw(canvas, company, priceSeries, dataSource) {
    if (!canvas || !company) return;
    const bounds = canvas.getBoundingClientRect();
    if (!bounds.width || !bounds.height) return;
    const ratio = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = Math.round(bounds.width * ratio);
    canvas.height = Math.round(bounds.height * ratio);
    const ctx = canvas.getContext("2d");
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
    const width = bounds.width;
    const height = bounds.height;
    const pad = { top: 15, right: 14, bottom: 23, left: 45 };
    const plotW = width - pad.left - pad.right;
    const plotH = height - pad.top - pad.bottom;
    const liveSeries = dataSource === "LIVE_ANGEL_ONE"
      && Array.isArray(priceSeries) && priceSeries.length > 0;
    if (!liveSeries) return;
    canvas.setAttribute("aria-label", "Daily closing prices and trading volume for " + company.symbol);
    const points = priceSeries;
    const count = points.length;
    const closes = points.map(function (point) { return Number(point.close); });
    let min = Math.min.apply(null, closes) * .985;
    let max = Math.max.apply(null, closes) * 1.015;
    if (max === min) { min -= 1; max += 1; }
    const x = function (i) { return pad.left + (count === 1 ? .5 : i / (count - 1)) * plotW; };
    const y = function (price) { return pad.top + (max - price) / (max - min) * plotH; };
    ctx.clearRect(0, 0, width, height);
    ctx.font = "9px DM Sans, sans-serif";
    ctx.textAlign = "right";
    for (let i = 0; i <= 4; i++) {
      const gy = pad.top + i * plotH / 4;
      ctx.strokeStyle = "#E5E0F3";
      ctx.lineWidth = 1;
      ctx.beginPath(); ctx.moveTo(pad.left, gy); ctx.lineTo(width - pad.right, gy); ctx.stroke();
      ctx.fillStyle = "#6B7280";
      ctx.fillText((max - i * (max - min) / 4).toFixed(0), pad.left - 7, gy + 3);
    }
    const volumes = points.map(function (point) { return Number(point.volume) || 0; });
    const maxVolume = Math.max.apply(null, volumes) || 1;
    for (let i = 0; i < count; i++) {
      const volume = volumes[i] / maxVolume;
      const barH = volume * plotH * .45;
      const liveSpike = points[i].spike;
      ctx.fillStyle = liveSpike ? "rgba(217,119,6,.5)" : "rgba(109,40,217,.18)";
      ctx.fillRect(x(i) - 2.5, pad.top + plotH - barH, 5, barH);
    }
    ctx.beginPath();
    closes.forEach(function (value, index) {
      const pointX = pad.left + (index / Math.max(1, count - 1)) * plotW;
      if (!index) ctx.moveTo(pointX, y(value)); else ctx.lineTo(pointX, y(value));
    });
    ctx.strokeStyle = "#6D28D9";
    ctx.lineWidth = 2;
    ctx.stroke();
    points.forEach(function (point, index) {
      if (!point.spike) return;
      ctx.beginPath(); ctx.arc(x(index), y(closes[index]), 4.5, 0, Math.PI * 2);
      ctx.fillStyle = "#D97706"; ctx.fill();
      ctx.strokeStyle = "#FFFFFF"; ctx.lineWidth = 2; ctx.stroke();
    });
    ctx.fillStyle = "#6B7280";
    ctx.textAlign = "left";
    ctx.fillText(points[0].date, pad.left, height - 4);
    ctx.textAlign = "right";
    ctx.fillText(points[points.length - 1].date, width - pad.right, height - 4);
  }

  window.ScopeWingChart = { draw: draw };
})();
