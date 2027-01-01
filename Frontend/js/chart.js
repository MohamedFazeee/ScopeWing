(function () {
  "use strict";

  function draw(canvas, company, priceSeries, dataSource, period) {
    if (!canvas || !company || !Array.isArray(priceSeries) || !priceSeries.length) return;
    const bounds = canvas.getBoundingClientRect();
    if (!bounds.width || !bounds.height) return;
    const ratio = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = Math.round(bounds.width * ratio);
    canvas.height = Math.round(bounds.height * ratio);
    const ctx = canvas.getContext("2d");
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0);

    const width = bounds.width;
    const height = bounds.height;
    const pad = { top: 18, right: 58, bottom: 32, left: 12 };
    const plotW = width - pad.left - pad.right;
    const plotH = height - pad.top - pad.bottom;
    let points = priceSeries.filter(function (point) {
      return point && point.open != null && point.high != null && point.low != null && point.close != null;
    }).slice();
    const limit = period === "1D" ? 1 : period === "1W" ? 5 : period === "1M" ? 22 : 252;
    points = points.slice(-limit);
    if (!points.length) return;

    canvas.dataset.period = period || "1M";
    canvas.setAttribute("aria-label", "Candlestick chart for " + company.symbol);
    ctx.clearRect(0, 0, width, height);
    ctx.font = "10px Segoe UI, Arial, sans-serif";

    let min = Infinity;
    let max = -Infinity;
    points.forEach(function (point) {
      min = Math.min(min, Number(point.low));
      max = Math.max(max, Number(point.high));
    });
    if (!Number.isFinite(min) || !Number.isFinite(max)) return;
    if (max === min) { min -= 1; max += 1; }
    const range = max - min;
    min -= range * 0.04;
    max += range * 0.04;
    const y = function (value) {
      return pad.top + (max - Number(value)) / (max - min) * plotH;
    };
    const x = function (index) {
      return pad.left + (points.length === 1 ? plotW / 2 : index / (points.length - 1) * plotW);
    };

    ctx.textAlign = "right";
    ctx.textBaseline = "middle";
    for (let i = 0; i <= 5; i++) {
      const gy = pad.top + i * plotH / 5;
      const value = max - i * (max - min) / 5;
      ctx.strokeStyle = "#ECEAF2";
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(pad.left, gy);
      ctx.lineTo(width - pad.right, gy);
      ctx.stroke();
      ctx.fillStyle = "#7C8494";
      ctx.fillText(Number(value).toLocaleString("en-IN", { maximumFractionDigits: 2 }),
        width - 8, gy);
    }

    const candleW = Math.max(3, Math.min(12, plotW / points.length * 0.58));
    points.forEach(function (point, index) {
      const px = x(index);
      const open = Number(point.open);
      const high = Number(point.high);
      const low = Number(point.low);
      const close = Number(point.close);
      const positive = close >= open;
      ctx.strokeStyle = positive ? "#059669" : "#DC2626";
      ctx.fillStyle = positive ? "#059669" : "#DC2626";
      ctx.lineWidth = 1.2;
      ctx.beginPath();
      ctx.moveTo(px, y(high));
      ctx.lineTo(px, y(low));
      ctx.stroke();
      const bodyTop = y(Math.max(open, close));
      const bodyBottom = y(Math.min(open, close));
      const bodyH = Math.max(1, bodyBottom - bodyTop);
      ctx.fillRect(px - candleW / 2, bodyTop, candleW, bodyH);
    });

    ctx.textAlign = "left";
    ctx.textBaseline = "alphabetic";
    ctx.fillStyle = "#7C8494";
    ctx.fillText(points[0].date || "", pad.left, height - 8);
    ctx.textAlign = "right";
    ctx.fillText(points[points.length - 1].date || "", width - pad.right, height - 8);

    canvas.onmousemove = function (event) {
      const rect = canvas.getBoundingClientRect();
      const mouseX = event.clientX - rect.left;
      if (mouseX < pad.left || mouseX > width - pad.right) return;
      const index = Math.max(0, Math.min(points.length - 1,
        Math.round((mouseX - pad.left) / plotW * (points.length - 1))));
      const point = points[index];
      const oldTitle = canvas.getAttribute("aria-label");
      canvas.setAttribute("aria-label", oldTitle + ". " + point.date
        + ", open " + point.open + ", high " + point.high + ", low " + point.low
        + ", close " + point.close);
    };
  }

  window.ScopeWingChart = { draw: draw };
})();
