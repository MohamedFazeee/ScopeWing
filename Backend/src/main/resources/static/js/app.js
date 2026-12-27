(function () {
    "use strict";

    const byId = function (id) { return document.getElementById(id); };

    function safeHttpUrl(raw) {
        if (!raw || typeof raw !== "string") {
            return null;
        }
        try {
            const parsed = new URL(raw);
            if (parsed.protocol === "https:" || parsed.protocol === "http:") {
                return parsed.toString();
            }
        } catch (_err) {
            return null;
        }
        return null;
    }

    function clearEl(el) {
        while (el.firstChild) {
            el.removeChild(el.firstChild);
        }
    }

    function addBadge(el, text, kind) {
        el.textContent = text;
        el.className = "badge badge-" + (kind || "neutral");
    }

    function createCell(text) {
        const td = document.createElement("td");
        td.textContent = text !== null && text !== undefined ? String(text) : "—";
        return td;
    }

    function createMetricCard(label, value) {
        const card = document.createElement("div");
        card.className = "metric-card";
        const lbl = document.createElement("div");
        lbl.className = "metric-label";
        lbl.textContent = label;
        const val = document.createElement("div");
        val.className = "metric-value";
        val.textContent = value;
        card.appendChild(lbl);
        card.appendChild(val);
        return card;
    }

    function fmtNum(value, suffix) {
        if (value === null || value === undefined || value === "") {
            return "Not available";
        }
        return String(value) + (suffix || "");
    }

    function fmtTime(iso) {
        if (!iso) {
            return "—";
        }
        const d = new Date(iso);
        return Number.isNaN(d.getTime()) ? String(iso) : d.toLocaleString("en-IN");
    }

    function showOnlyState(activeId) {
        ["emptyState", "loadingState", "errorState", "reportContainer"].forEach(function (id) {
            const el = byId(id);
            if (id === activeId) {
                el.classList.remove("hidden");
            } else {
                el.classList.add("hidden");
            }
        });
        byId("printBtn").classList.toggle("hidden", activeId !== "reportContainer");
    }

    async function checkHealth() {
        const badge = byId("healthBadge");
        try {
            const res = await fetch("/api/health", { headers: { "Accept": "application/json" } });
            if (!res.ok) {
                throw new Error("HTTP " + res.status);
            }
            const data = await res.json();
            if (data.database === "UP") {
                addBadge(badge, "API & DB Online", "success");
            } else {
                addBadge(badge, "API Online (DB " + (data.database || "Unavailable") + ")", "warning");
            }
        } catch (_err) {
            addBadge(badge, "Service Unreachable", "danger");
        }
    }

    function renderFundamentals(fund) {
        const grid = byId("fundamentalsGrid");
        clearEl(grid);
        byId("fundamentalsMeta").textContent = fund && fund.available
            ? ("Source: " + fund.sourceName + " · Period: " + fund.periodLabel)
            : "Source: Not available";
        byId("fundamentalsNote").textContent = fund && fund.note ? fund.note : "";

        grid.appendChild(createMetricCard("Market Cap (Cr)", fund && fund.available ? fmtNum(fund.marketCapCr, "") : "Not available"));
        grid.appendChild(createMetricCard("P/E Ratio", fund && fund.available ? fmtNum(fund.peRatio, "") : "Not available"));
        grid.appendChild(createMetricCard("P/B Ratio", fund && fund.available ? fmtNum(fund.pbRatio, "") : "Not available"));
        grid.appendChild(createMetricCard("Debt / Equity", fund && fund.available ? fmtNum(fund.debtToEquity, "") : "Not available"));
        grid.appendChild(createMetricCard("ROE", fund && fund.available ? fmtNum(fund.roePct, "%") : "Not available"));
        grid.appendChild(createMetricCard("Rev Growth YoY", fund && fund.available ? fmtNum(fund.revenueGrowthYoyPct, "%") : "Not available"));
        grid.appendChild(createMetricCard("Net Margin", fund && fund.available ? fmtNum(fund.netMarginPct, "%") : "Not available"));
        grid.appendChild(createMetricCard("Period", fund && fund.periodLabel ? fund.periodLabel : "Not available"));
    }

    function renderMarket(market) {
        const grid = byId("marketMetricsGrid");
        clearEl(grid);
        const feedStatus = market && market.announcementFeedStatus ? market.announcementFeedStatus : "Unchecked";
        addBadge(byId("marketFeedBadge"), "Announcements: " + feedStatus, feedStatus === "Unchecked" ? "warning" : "info");

        grid.appendChild(createMetricCard("Sessions Analyzed", market ? String(market.sessionCount) : "0"));
        grid.appendChild(createMetricCard("Latest Close (INR)", market && market.latestClose !== undefined ? fmtNum(market.latestClose, "") : "Not available"));
        grid.appendChild(createMetricCard("ATR(14)", market && market.atr14 !== undefined ? fmtNum(market.atr14, "") : "Not available"));
        grid.appendChild(createMetricCard("RSI(14)", market && market.rsi14 !== undefined ? fmtNum(market.rsi14, "") : "Not available"));
        byId("marketNote").textContent = market && market.note ? market.note : "";

        const canvas = byId("priceChart");
        const tooltip = byId("chartTooltip");
        if (market && market.priceSeries && market.priceSeries.length > 0) {
            canvas.parentElement.parentElement.classList.remove("hidden");
            window.ScopeWingChart.renderPriceVolumeChart(canvas, tooltip, market.priceSeries, market.spikes || []);
        } else {
            canvas.parentElement.parentElement.classList.add("hidden");
        }

        const spikesContainer = byId("spikesContainer");
        const tbody = byId("spikesTableBody");
        clearEl(tbody);
        const spikes = market && market.spikes ? market.spikes : [];
        if (spikes.length === 0) {
            spikesContainer.classList.add("hidden");
            return;
        }
        spikesContainer.classList.remove("hidden");
        spikes.forEach(function (s) {
            const tr = document.createElement("tr");
            tr.appendChild(createCell(s.tradeDate));
            tr.appendChild(createCell(s.dailyReturnPct + "%"));
            tr.appendChild(createCell(s.returnZScore));
            tr.appendChild(createCell(s.volumeZScore));

            const classTd = document.createElement("td");
            const badge = document.createElement("span");
            const kind = s.classification === "EXPECTED_NEWS_BACKED"
                ? "success"
                : s.classification === "SUSPICIOUS_NO_ANNOUNCEMENT"
                    ? "danger"
                    : "warning";
            addBadge(badge, s.classificationLabel, kind);
            classTd.appendChild(badge);
            tr.appendChild(classTd);

            tr.appendChild(createCell(s.rationale));
            tbody.appendChild(tr);
        });
    }

    function renderNews(news) {
        const status = news && news.overallStatus ? news.overallStatus : "Unchecked";
        const kind = status === "All sources checked" ? "success" : status === "Unchecked" ? "warning" : "info";
        addBadge(byId("newsStatusBadge"), status, kind);

        const notesList = byId("newsNotesList");
        clearEl(notesList);
        (news && news.sourceNotes ? news.sourceNotes : []).forEach(function (n) {
            const li = document.createElement("li");
            li.textContent = n;
            notesList.appendChild(li);
        });

        const list = byId("newsList");
        clearEl(list);
        const items = news && news.items ? news.items : [];
        if (items.length === 0) {
            const empty = document.createElement("p");
            empty.className = "muted-note";
            empty.textContent = "No matched headlines or announcements for the checked sources.";
            list.appendChild(empty);
            return;
        }

        items.forEach(function (item) {
            const card = document.createElement("article");
            card.className = "news-item";

            const top = document.createElement("div");
            top.className = "news-item-top";

            const safeUrl = safeHttpUrl(item.url);
            if (safeUrl) {
                const a = document.createElement("a");
                a.className = "news-link";
                a.href = safeUrl;
                a.target = "_blank";
                a.rel = "noopener noreferrer";
                a.textContent = item.title;
                top.appendChild(a);
            } else {
                const span = document.createElement("span");
                span.className = "news-link";
                span.textContent = item.title;
                top.appendChild(span);
            }

            const tagBadge = document.createElement("span");
            const tagKind = item.tag === "OFFICIAL"
                ? "success"
                : item.tag === "PROMOTIONAL_HYPE"
                    ? "danger"
                    : "warning";
            addBadge(tagBadge, item.tagLabel || item.tag, tagKind);
            top.appendChild(tagBadge);
            card.appendChild(top);

            const meta = document.createElement("div");
            meta.className = "news-meta";
            meta.textContent = (item.sourceName || "Unknown source") + " · " + fmtTime(item.publishedAt);
            card.appendChild(meta);

            const rationale = document.createElement("p");
            rationale.className = "news-rationale";
            rationale.textContent = item.rationale || "";
            card.appendChild(rationale);

            list.appendChild(card);
        });
    }

    function renderEvidence(evidence) {
        const tbody = byId("evidenceTableBody");
        clearEl(tbody);
        (evidence || []).forEach(function (ev) {
            const tr = document.createElement("tr");
            tr.appendChild(createCell(ev.pillar));
            tr.appendChild(createCell(ev.ruleId));
            tr.appendChild(createCell(ev.finding));
            tr.appendChild(createCell(ev.pointsDeducted > 0 ? ("-" + ev.pointsDeducted) : "0"));

            const srcTd = document.createElement("td");
            const safeUrl = safeHttpUrl(ev.sourceUrl);
            if (safeUrl) {
                const a = document.createElement("a");
                a.className = "news-link";
                a.href = safeUrl;
                a.target = "_blank";
                a.rel = "noopener noreferrer";
                a.textContent = ev.sourceName || "Source";
                srcTd.appendChild(a);
            } else {
                srcTd.textContent = ev.sourceName || "—";
            }
            tr.appendChild(srcTd);
            tr.appendChild(createCell(fmtTime(ev.timestamp)));
            tbody.appendChild(tr);
        });
    }

    function renderReport(report) {
        byId("syntheticBanner").classList.toggle("hidden", !report.containsSyntheticData);
        byId("reportIdText").textContent = report.reportId;
        byId("reportTimeText").textContent = fmtTime(report.generatedAt);

        const id = report.identity;
        byId("overviewHeading").textContent = id.matchedName
            ? (id.matchedName + (id.matchedSymbol ? " (" + id.matchedSymbol + ")" : ""))
            : ("Lookup: " + id.query);

        const vKind = id.status === "VERIFIED_LISTED"
            ? "success"
            : id.status === "LOOKALIKE_ALERT"
                ? "danger"
                : "warning";
        addBadge(byId("verificationBadge"), id.statusLabel, vKind);

        const exBadge = byId("exchangeBadge");
        if (id.exchange) {
            exBadge.textContent = id.exchange;
            exBadge.classList.remove("hidden");
        } else {
            exBadge.classList.add("hidden");
        }

        const cinBadge = byId("cinBadge");
        if (id.matchedCin) {
            cinBadge.textContent = "CIN: " + id.matchedCin;
            cinBadge.classList.remove("hidden");
        } else {
            cinBadge.classList.add("hidden");
        }

        const lookalikeBox = byId("lookalikeWarningBox");
        if (id.lookalikeWarning) {
            lookalikeBox.textContent = id.lookalikeWarning;
            lookalikeBox.classList.remove("hidden");
        } else {
            lookalikeBox.classList.add("hidden");
        }

        const score = report.score;
        byId("scoreValue").textContent = score.totalScore !== null && score.totalScore !== undefined
            ? (score.totalScore + " / 100")
            : "N/A";
        byId("scoreBand").textContent = score.bandLabel || "";
        byId("scoreNote").textContent = score.note || "";

        byId("pillarFund").textContent = score.fundamentalsDeducted + " / 30 deducted";
        byId("pillarMarket").textContent = score.marketActivityDeducted + " / 35 deducted";
        byId("pillarPromo").textContent = score.promotionRiskDeducted + " / 25 deducted";
        byId("pillarProfile").textContent = score.profileMismatchDeducted + " / 10 deducted";

        const summary = report.summary;
        byId("summaryText").textContent = summary.text || "";
        const genLabel = summary.generator === "gemini"
            ? "Gemini AI"
            : ("Template" + (summary.fallbackReason ? " (" + summary.fallbackReason + ")" : ""));
        addBadge(byId("summaryGeneratorBadge"), genLabel, summary.generator === "gemini" ? "info" : "neutral");

        renderFundamentals(report.fundamentals);
        renderMarket(report.marketActivity);
        renderNews(report.news);
        renderEvidence(score.evidence);

        showOnlyState("reportContainer");
    }

    byId("analyzeForm").addEventListener("submit", async function (evt) {
        evt.preventDefault();
        const query = byId("queryInput").value.trim();
        const cin = byId("cinInput").value.trim();
        const age = Number(byId("ageInput").value);
        const risk = byId("riskInput").value;

        if (query.length < 2 || query.length > 100) {
            byId("errorMessage").textContent = "Please enter a company name or symbol between 2 and 100 characters.";
            showOnlyState("errorState");
            return;
        }
        if (!Number.isFinite(age) || age < 18 || age > 100) {
            byId("errorMessage").textContent = "Age must be between 18 and 100.";
            showOnlyState("errorState");
            return;
        }
        const btn = byId("submitBtn");
        btn.disabled = true;
        showOnlyState("loadingState");

        try {
            const payload = { query: query, age: age, risk: risk };
            if (cin) {
                payload.cin = cin;
            }
            const res = await fetch("/api/analyze", {
                method: "POST",
                headers: { "Content-Type": "application/json", "Accept": "application/json" },
                body: JSON.stringify(payload)
            });
            const body = await res.json().catch(function () { return {}; });
            if (!res.ok) {
                throw new Error(body.error || ("Request failed with status " + res.status));
            }
            renderReport(body);
        } catch (err) {
            byId("errorMessage").textContent = err && err.message
                ? err.message
                : "An unexpected error occurred. Please try again.";
            showOnlyState("errorState");
        } finally {
            btn.disabled = false;
        }
    });

    byId("printBtn").addEventListener("click", function () {
        window.print();
    });

    checkHealth();
})();
