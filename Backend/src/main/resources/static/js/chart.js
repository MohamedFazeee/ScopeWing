(function () {
    "use strict";

    function spikeColor(classification) {
        if (classification === "EXPECTED_NEWS_BACKED") {
            return "#059669";
        }
        if (classification === "SUSPICIOUS_NO_ANNOUNCEMENT") {
            return "#DC2626";
        }
        return "#D97706";
    }

    function renderPriceVolumeChart(canvas, tooltip, priceSeries, spikes) {
        if (!canvas || !priceSeries || priceSeries.length === 0) {
            return;
        }
        const ctx = canvas.getContext("2d");
        const w = canvas.width;
        const h = canvas.height;
        ctx.clearRect(0, 0, w, h);

        const padLeft = 64;
        const padRight = 22;
        const padTop = 20;
        const padBottom = 42;
        const plotW = w - padLeft - padRight;
        const plotH = h - padTop - padBottom;

        const spikeMap = new Map();
        (spikes || []).forEach(function (s) {
            spikeMap.set(s.tradeDate, s);
        });

        const closes = priceSeries.map(function (p) { return Number(p.close); });
        const volumes = priceSeries.map(function (p) { return Number(p.volume); });
        let minP = Math.min.apply(null, closes);
        let maxP = Math.max.apply(null, closes);
        if (maxP === minP) {
            minP -= 1;
            maxP += 1;
        } else {
            const margin = (maxP - minP) * 0.1;
            minP -= margin;
            maxP += margin;
        }
        const maxV = Math.max.apply(null, volumes) || 1;

        const n = priceSeries.length;
        const xFor = function (i) {
            return n === 1 ? padLeft + plotW / 2 : padLeft + (i / (n - 1)) * plotW;
        };
        const yForPrice = function (p) {
            return padTop + ((maxP - p) / (maxP - minP)) * plotH;
        };

        // Background grid lines
        ctx.strokeStyle = "#E2E8F0";
        ctx.lineWidth = 1;
        ctx.font = "11px -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif";
        ctx.fillStyle = "#475569";

        for (let g = 0; g <= 4; g++) {
            const y = padTop + (g / 4) * plotH;
            ctx.beginPath();
            ctx.moveTo(padLeft, y);
            ctx.lineTo(w - padRight, y);
            ctx.stroke();

            const val = maxP - (g / 4) * (maxP - minP);
            ctx.textAlign = "right";
            ctx.fillText(val.toFixed(1), padLeft - 8, y + 4);
        }

        // Volume bars (bottom 32% of plot)
        const volMaxH = plotH * 0.32;
        const barW = Math.max(3, Math.min(18, (plotW / n) * 0.58));
        priceSeries.forEach(function (pt, i) {
            const x = xFor(i);
            const vh = (Number(pt.volume) / maxV) * volMaxH;
            const spike = spikeMap.get(pt.date);
            ctx.fillStyle = spike ? "rgba(220, 38, 38, 0.25)" : "rgba(148, 163, 184, 0.38)";
            ctx.fillRect(x - barW / 2, padTop + plotH - vh, barW, vh);
        });

        // Close price line
        ctx.strokeStyle = "#1E3A8A";
        ctx.lineWidth = 2.2;
        ctx.beginPath();
        priceSeries.forEach(function (pt, i) {
            const x = xFor(i);
            const y = yForPrice(Number(pt.close));
            if (i === 0) {
                ctx.moveTo(x, y);
            } else {
                ctx.lineTo(x, y);
            }
        });
        ctx.stroke();

        // Spike markers
        const hitPoints = [];
        priceSeries.forEach(function (pt, i) {
            const x = xFor(i);
            const y = yForPrice(Number(pt.close));
            const spike = spikeMap.get(pt.date);
            hitPoints.push({ x: x, y: y, pt: pt, spike: spike });

            if (spike) {
                ctx.fillStyle = spikeColor(spike.classification);
                ctx.beginPath();
                ctx.arc(x, y, 6, 0, Math.PI * 2);
                ctx.fill();
                ctx.strokeStyle = "#FFFFFF";
                ctx.lineWidth = 1.5;
                ctx.stroke();
            }
        });

        // X-axis date ticks
        ctx.fillStyle = "#475569";
        ctx.textAlign = "center";
        const step = Math.max(1, Math.floor(n / 6));
        for (let i = 0; i < n; i += step) {
            ctx.fillText(priceSeries[i].date, xFor(i), h - 14);
        }
        if ((n - 1) % step !== 0) {
            ctx.fillText(priceSeries[n - 1].date, xFor(n - 1), h - 14);
        }

        // Hover tooltip (textContent only — XSS-safe)
        canvas.onmousemove = function (evt) {
            const rect = canvas.getBoundingClientRect();
            const mx = (evt.clientX - rect.left) * (canvas.width / rect.width);
            let nearest = null;
            let bestDist = Infinity;
            hitPoints.forEach(function (hp) {
                const dist = Math.abs(hp.x - mx);
                if (dist < bestDist) {
                    bestDist = dist;
                    nearest = hp;
                }
            });
            if (!nearest || bestDist > 30) {
                tooltip.classList.add("hidden");
                return;
            }
            const lines = [
                nearest.pt.date,
                "Close: ₹" + Number(nearest.pt.close).toFixed(2),
                "Volume: " + Number(nearest.pt.volume).toLocaleString("en-IN")
            ];
            if (nearest.pt.dailyReturnPct !== null && nearest.pt.dailyReturnPct !== undefined) {
                lines.push("Return: " + nearest.pt.dailyReturnPct.toFixed(2) + "%");
            }
            if (nearest.spike) {
                lines.push("Spike: " + nearest.spike.classificationLabel);
            }
            tooltip.textContent = lines.join("\n");
            tooltip.classList.remove("hidden");
            const leftPx = Math.min(rect.width - 200, Math.max(8, evt.clientX - rect.left + 12));
            tooltip.style.left = leftPx + "px";
            tooltip.style.top = "12px";
        };
        canvas.onmouseleave = function () {
            tooltip.classList.add("hidden");
        };
    }

    window.ScopeWingChart = {
        renderPriceVolumeChart: renderPriceVolumeChart
    };
})();
