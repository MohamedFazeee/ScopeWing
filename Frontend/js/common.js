(function () {
  "use strict";

  function readStored(key, fallback) {
    try {
      const value = localStorage.getItem(key);
      return value ? JSON.parse(value) : fallback;
    } catch (error) {
      console.warn("Could not read local ScopeWing preferences.", error);
      return fallback;
    }
  }

  function writeStored(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch (error) {
      console.warn("Could not save local ScopeWing preferences.", error);
    }
  }

  function getToken() {
    return localStorage.getItem("scopewing.token");
  }

  async function api(path, options) {
    const opts = Object.assign({ headers: { Accept: "application/json" } }, options || {});
    opts.headers = Object.assign({}, opts.headers || {});
    const token = getToken();
    if (token) opts.headers.Authorization = "Bearer " + token;
    if (opts.body && typeof opts.body !== "string") {
      opts.headers["Content-Type"] = "application/json";
      opts.body = JSON.stringify(opts.body);
    }
    const response = await fetch(path, opts);
    let body = {};
    try { body = await response.json(); } catch (_error) { body = {}; }
    if (!response.ok) {
      if (response.status === 401 && token) {
        localStorage.removeItem("scopewing.token");
        localStorage.removeItem("scopewing.user");
      }
      throw new Error(body.message || body.error || "Request failed (" + response.status + ").");
    }
    return body;
  }

  function getUser() {
    return readStored("scopewing.user", null);
  }

  function setSession(session) {
    localStorage.setItem("scopewing.token", session.token);
    writeStored("scopewing.user", session.user);
  }

  function clearSession() {
    localStorage.removeItem("scopewing.token");
    localStorage.removeItem("scopewing.user");
  }

  function listLocal(key) {
    const value = readStored(key, []);
    return Array.isArray(value) ? value : [];
  }

  function storeLocal(key, value) {
    writeStored(key, value);
  }

  function escapeText(value) {
    return String(value == null ? "" : value).replace(/[&<>"']/g, function (char) {
      return ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[char];
    });
  }

  function formatINR(value, compact) {
    const amount = Number(value);
    if (!Number.isFinite(amount)) return "—";
    return new Intl.NumberFormat("en-IN", compact
      ? { style: "currency", currency: "INR", notation: "compact", maximumFractionDigits: 1 }
      : { style: "currency", currency: "INR", maximumFractionDigits: 2 }).format(amount);
  }

  function navigateToCompany(query) {
    const value = String(query || "").trim();
    if (value.length >= 2) {
      location.href = "/company.html?q=" + encodeURIComponent(value);
    }
  }

  function attachCompanyAutocomplete(input, form) {
    if (!input || !form) return;
    const suggestions = document.createElement("div");
    suggestions.className = "company-suggestions hidden";
    suggestions.id = "company-suggestions-" + Math.random().toString(36).slice(2, 9);
    suggestions.setAttribute("role", "listbox");
    input.setAttribute("autocomplete", "off");
    input.setAttribute("aria-autocomplete", "list");
    input.setAttribute("aria-controls", suggestions.id);
    input.setAttribute("aria-expanded", "false");
    form.appendChild(suggestions);

    let requestNumber = 0;
    let debounceTimer = null;
    let activeIndex = -1;

    function positionSuggestions() {
      const bounds = form.getBoundingClientRect();
      const width = Math.min(380, window.innerWidth * 0.9);
      const left = Math.max(12, Math.min(bounds.left, window.innerWidth - width - 12));
      suggestions.style.left = (left - bounds.left - form.clientLeft) + "px";
      suggestions.style.width = width + "px";
    }

    function closeSuggestions() {
      suggestions.classList.add("hidden");
      suggestions.replaceChildren();
      input.setAttribute("aria-expanded", "false");
      activeIndex = -1;
    }

    function showMessage(message) {
      suggestions.replaceChildren();
      const status = document.createElement("div");
      status.className = "suggestion-status";
      status.textContent = message;
      suggestions.appendChild(status);
      positionSuggestions();
      suggestions.classList.remove("hidden");
      input.setAttribute("aria-expanded", "true");
    }

    function selectOption(index) {
      const options = suggestions.querySelectorAll("button[data-symbol]");
      options.forEach(function (option, optionIndex) {
        const selected = optionIndex === index;
        option.classList.toggle("selected", selected);
        option.setAttribute("aria-selected", String(selected));
      });
      activeIndex = index;
    }

    async function loadSuggestions(value, currentRequest) {
      try {
        const matches = await window.ScopeWing.api("/api/companies/search?q=" + encodeURIComponent(value));
        if (currentRequest !== requestNumber || input.value.trim() !== value) return;
        suggestions.replaceChildren();
        if (!Array.isArray(matches) || !matches.length) {
          showMessage("No matching NSE/BSE listings, indices, futures, or commodities found.");
          return;
        }
        matches.forEach(function (match, index) {
          const option = document.createElement("button");
          option.type = "button";
          option.className = "search-suggestion";
          option.setAttribute("role", "option");
          option.setAttribute("aria-selected", "false");
          option.dataset.symbol = match.symbol;
          const companyName = document.createElement("span");
          companyName.className = "suggestion-name";
          companyName.textContent = match.companyName;
          const detail = document.createElement("small");
          detail.textContent = match.symbol + " · " + match.exchange;
          const copy = document.createElement("span");
          copy.className = "suggestion-copy";
          copy.append(companyName, detail);
          const assetType = String(match.assetType || "EQUITY").toUpperCase();
          const badge = document.createElement("span");
          const taggedType = ["ETF", "INDEX", "FUT", "MCX", "COMMODITY"].includes(assetType);
          badge.className = "suggestion-badge suggestion-badge--"
            + (taggedType ? assetType.toLowerCase() : "exchange");
          badge.textContent = taggedType
            ? assetType : match.exchange;
          option.append(copy, badge);
          option.addEventListener("pointerdown", function (event) { event.preventDefault(); });
          option.addEventListener("click", function () { navigateToCompany(match.symbol); });
          suggestions.appendChild(option);
          if (index === 0) option.setAttribute("aria-label", match.companyName + ", " + detail.textContent);
        });
        positionSuggestions();
        suggestions.classList.remove("hidden");
        input.setAttribute("aria-expanded", "true");
      } catch (_error) {
        if (currentRequest === requestNumber) {
          showMessage("Suggestions unavailable. You can still search this query.");
        }
      }
    }

    input.addEventListener("input", function () {
      window.clearTimeout(debounceTimer);
      const value = input.value.trim();
      const currentRequest = ++requestNumber;
      activeIndex = -1;
      if (value.length < 2) {
        closeSuggestions();
        return;
      }
      debounceTimer = window.setTimeout(function () {
        loadSuggestions(value, currentRequest);
      }, 250);
    });
    input.addEventListener("keydown", function (event) {
      const options = suggestions.querySelectorAll("button[data-symbol]");
      if (event.key === "Escape") {
        closeSuggestions();
      } else if (event.key === "ArrowDown" && options.length) {
        event.preventDefault();
        selectOption(Math.min(activeIndex + 1, options.length - 1));
      } else if (event.key === "ArrowUp" && options.length) {
        event.preventDefault();
        selectOption(Math.max(activeIndex - 1, 0));
      } else if (event.key === "Enter" && activeIndex >= 0 && options[activeIndex]) {
        event.preventDefault();
        navigateToCompany(options[activeIndex].dataset.symbol);
      }
    });
    document.addEventListener("pointerdown", function (event) {
      if (!form.contains(event.target)) closeSuggestions();
    });
    window.addEventListener("resize", function () {
      if (!suggestions.classList.contains("hidden")) positionSuggestions();
    });
  }

  function initializeCompanySearch() {
    const header = document.querySelector(".topbar");
    const nav = header ? header.querySelector(".main-nav") : null;
    if (header && nav && !header.querySelector(".header-search")) {
      const form = document.createElement("form");
      form.className = "header-search";
      form.setAttribute("role", "search");
      const input = document.createElement("input");
      input.type = "search";
      input.placeholder = "Company or ticker";
      input.setAttribute("aria-label", "Search companies, ETFs, indices, futures, or commodities");
      input.required = true;
      input.minLength = 2;
      const button = document.createElement("button");
      button.type = "submit";
      button.setAttribute("aria-label", "Search companies");
      button.textContent = "⌕";
      form.append(input, button);
      form.addEventListener("submit", function (event) {
        event.preventDefault();
        navigateToCompany(input.value);
      });
      const menuButton = header.querySelector(".menu-toggle");
      header.insertBefore(form, menuButton || nav);
      attachCompanyAutocomplete(input, form);
    }

    const homeInput = document.getElementById("company-search");
    if (homeInput) {
      attachCompanyAutocomplete(homeInput, homeInput.closest("form"));
    }
  }

  function initializeActiveNavigation() {
    const currentPath = location.pathname || "/";
    const isAboutSection = currentPath === "/" && location.hash === "#about";
    document.querySelectorAll(".main-nav a").forEach(function (link) {
      const target = new URL(link.href, location.origin);
      let active = false;
      if (isAboutSection) {
        active = target.pathname === "/" && target.hash === "#about";
      } else if (currentPath === "/company.html") {
        active = target.pathname === "/market.html";
      } else {
        active = target.pathname === currentPath && !target.hash;
      }
      link.classList.toggle("active", active);
      if (active) link.setAttribute("aria-current", "page");
      else link.removeAttribute("aria-current");
    });
  }

  function init() {
    document.querySelectorAll("[data-year]").forEach(function (el) {
      el.textContent = String(new Date().getFullYear());
    });
    const menuButton = document.querySelector(".menu-toggle");
    const nav = document.querySelector(".main-nav");
    if (menuButton && nav) {
      menuButton.addEventListener("click", function () {
        const open = nav.classList.toggle("open");
        menuButton.setAttribute("aria-expanded", String(open));
      });
    }
    const user = getUser();
    document.querySelectorAll("[data-auth-link]").forEach(function (link) {
      if (user && getToken()) {
        link.textContent = "Profile";
        link.href = "/profile.html";
      }
      const activePath = user && getToken() ? "/profile.html" : "/login.html";
      const active = location.pathname === activePath;
      link.classList.toggle("active", active);
      if (active) link.setAttribute("aria-current", "page");
      else link.removeAttribute("aria-current");
    });
    initializeActiveNavigation();
    window.addEventListener("hashchange", initializeActiveNavigation);
    window.addEventListener("popstate", initializeActiveNavigation);
    initializeCompanySearch();
  }

  window.ScopeWing = {
    api: api,
    escapeText: escapeText,
    formatINR: formatINR,
    getToken: getToken,
    getUser: getUser,
    setSession: setSession,
    clearSession: clearSession,
    listLocal: listLocal,
    storeLocal: storeLocal
  };
  init();
})();
