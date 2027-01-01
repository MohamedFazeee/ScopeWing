(function () {
  "use strict";

  function create(container, onCrosshairMove) {
    if (!window.LightweightCharts) {
      throw new Error("The interactive chart library could not be loaded.");
    }

    const chart = window.LightweightCharts.createChart(container, {
      width: container.clientWidth,
      height: container.clientHeight,
      layout: {
        background: { color: "#FFFFFF" },
        textColor: "#6B7280",
        fontFamily: '"Segoe UI", Arial, sans-serif'
      },
      grid: {
        vertLines: { color: "#F1EFF6" },
        horzLines: { color: "#F1EFF6" }
      },
      crosshair: {
        mode: window.LightweightCharts.CrosshairMode.Normal,
        vertLine: { color: "#9B8AC7", width: 1, style: 2, labelBackgroundColor: "#6D28D9" },
        horzLine: { color: "#9B8AC7", width: 1, style: 2, labelBackgroundColor: "#6D28D9" }
      },
      rightPriceScale: { borderColor: "#E5E0F3", scaleMargins: { top: 0.1, bottom: 0.1 } },
      timeScale: {
        borderColor: "#E5E0F3",
        timeVisible: true,
        secondsVisible: false,
        rightOffset: 4,
        barSpacing: 9
      },
      handleScroll: { mouseWheel: true, pressedMouseMove: true, horzTouchDrag: true, vertTouchDrag: false },
      handleScale: { axisPressedMouseMove: true, mouseWheel: true, pinch: true }
    });

    const candleSeries = chart.addSeries(window.LightweightCharts.CandlestickSeries, {
      upColor: "#059669",
      downColor: "#DC2626",
      borderUpColor: "#059669",
      borderDownColor: "#DC2626",
      wickUpColor: "#059669",
      wickDownColor: "#DC2626",
      priceLineVisible: true,
      lastValueVisible: true
    });

    chart.subscribeCrosshairMove(function (param) {
      if (!param || !param.time || !param.seriesData) {
        onCrosshairMove(null);
        return;
      }
      onCrosshairMove(param.seriesData.get(candleSeries) || null);
    });

    let resizeObserver = null;
    if (window.ResizeObserver) {
      resizeObserver = new ResizeObserver(function () {
        chart.applyOptions({ width: container.clientWidth, height: container.clientHeight });
      });
      resizeObserver.observe(container);
    }

    return {
      hasData: false,
      setData: function (candles) {
        candleSeries.setData(candles);
        chart.timeScale().fitContent();
      },
      update: function (candle) {
        if (candle) candleSeries.update(candle);
      },
      destroy: function () {
        if (resizeObserver) resizeObserver.disconnect();
        chart.remove();
      }
    };
  }

  window.ScopeWingChart = { create: create };
})();
