(function () {
  "use strict";
  const scope = window.ScopeWing;
  const form = document.getElementById("profile-form");
  const message = document.getElementById("profile-message");
  const token = scope.getToken();

  function showMessage(text, success) {
    message.textContent = text;
    message.classList.toggle("success", Boolean(success));
    message.classList.remove("hidden");
  }

  function renderSaved() {
    renderWatchlist([]);
    renderReports(scope.listLocal("scopewing.reports"));
  }

  function renderWatchlist(watchlist) {
    const watchRoot = document.getElementById("watchlist-list");
    document.getElementById("watchlist-count").textContent = watchlist.length + (watchlist.length === 1 ? " company" : " companies");
    watchRoot.replaceChildren();
    if (!watchlist.length) {
      const empty = document.createElement("p"); empty.className = "empty-saved"; empty.textContent = "Your watchlist is empty. Explore a company to add it here."; watchRoot.appendChild(empty);
    }
    watchlist.forEach(function (item) {
      const row = document.createElement("article"); row.className = "saved-row";
      const info = document.createElement("div"); const title = document.createElement("h3"); title.textContent = item.companyName || item.name || item.symbol;
      const symbol = document.createElement("p"); symbol.textContent = item.symbol; info.append(title, symbol);
      const link = document.createElement("a"); link.href = "/company.html?q=" + encodeURIComponent(item.symbol); link.textContent = "Open →";
      const remove = document.createElement("button"); remove.type = "button"; remove.className = "text-button"; remove.textContent = "Remove";
      remove.addEventListener("click", async function () {
        remove.disabled = true;
        try {
          renderWatchlist(await scope.api("/api/watchlist/" + encodeURIComponent(item.symbol), { method: "DELETE" }));
        } catch (error) {
          showMessage("Could not remove " + item.symbol + ": " + error.message, false);
          remove.disabled = false;
        }
      });
      row.append(info, link, remove); watchRoot.appendChild(row);
    });

  }

  function renderReports(reports) {
    const reportsRoot = document.getElementById("reports-list"); reportsRoot.replaceChildren();
    if (!reports.length) {
      const empty = document.createElement("p"); empty.className = "empty-saved"; empty.textContent = "No saved company checks yet. Open a company while signed in to run an analysis."; reportsRoot.appendChild(empty);
    }
    reports.slice(0, 20).forEach(function (report) {
      const row = document.createElement("article"); row.className = "saved-row";
      const info = document.createElement("div"); const title = document.createElement("h3"); title.textContent = report.name || report.symbol || "Company check";
      const date = document.createElement("p"); date.textContent = report.generatedAt ? new Date(report.generatedAt).toLocaleString("en-IN") : "Saved report";
      if (report.score != null) date.textContent += " · Score " + report.score + " / 100";
      info.append(title, date);
      const link = document.createElement("a"); link.href = "/company.html?q=" + encodeURIComponent(report.symbol); link.textContent = "Review →";
      row.append(info, link); reportsRoot.appendChild(row);
    });
  }

  async function loadReports() {
    const localReports = scope.listLocal("scopewing.reports");
    try {
      const savedReports = await scope.api("/api/reports");
      const ids = new Set(savedReports.map(function (report) { return report.reportId; }));
      renderReports(savedReports.concat(localReports.filter(function (report) { return !ids.has(report.reportId); })));
    } catch (error) {
      showMessage("Your profile loaded, but saved audit reports could not be retrieved: " + error.message, false);
      renderReports(localReports);
    }

  }

  async function loadWatchlist() {
    try {
      renderWatchlist(await scope.api("/api/watchlist"));
    } catch (error) {
      renderWatchlist([]);
      showMessage("Your profile loaded, but the watchlist could not be retrieved: " + error.message, false);
    }
  }

  document.getElementById("logout-button").addEventListener("click", function () {
    scope.clearSession(); location.href = "/";
  });

  form.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (!form.reportValidity()) return;
    const button = form.querySelector("button[type=submit]"); button.disabled = true;
    const values = Object.fromEntries(new FormData(form).entries());
    const personalDetails = {
      fullName: values.fullName,
      phoneNumber: values.phoneNumber,
      city: values.city,
      state: values.state,
      address: values.address,
      occupation: values.occupation,
      preferredMaxPrice: values.preferredMaxPrice === "" ? null : Number(values.preferredMaxPrice),
      preferredMinMarketCapCr: values.preferredMinMarketCapCr === "" ? null : Number(values.preferredMinMarketCapCr),
      preferredMaxPeRatio: values.preferredMaxPeRatio === "" ? null : Number(values.preferredMaxPeRatio),
      preferredMinDailyVolume: values.preferredMinDailyVolume === "" ? null : Number(values.preferredMinDailyVolume)
    };
    try {
      const user = await scope.api("/api/auth/me", { method: "PUT", body: personalDetails });
      scope.storeLocal("scopewing.user", user);
      showMessage("Personal details saved.", true);
    } catch (error) {
      showMessage(error.message, false);
    } finally { button.disabled = false; }
  });

  async function loadProfile() {
    if (!token) { location.replace("/login.html"); return; }
    try {
      const user = await scope.api("/api/auth/me");
      scope.storeLocal("scopewing.user", user);
      Object.keys(user).forEach(function (key) {
        const input = form.elements.namedItem(key);
        if (input) input.value = user[key] == null ? "" : user[key];
      });
    } catch (error) {
      showMessage("Could not load your profile: " + error.message, false);
    }
    renderSaved();
    await Promise.all([loadReports(), loadWatchlist()]);
  }
  loadProfile();
})();
