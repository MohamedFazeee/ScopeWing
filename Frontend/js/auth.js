(function () {
  "use strict";
  const loginForm = document.getElementById("login-form");
  const signupForm = document.getElementById("signup-form");
  const message = document.getElementById("auth-error");
  const tabs = document.querySelectorAll("[data-auth-mode]");

  function getReturnUrl() {
    const candidate = new URLSearchParams(location.search).get("returnUrl");
    if (!candidate || !candidate.startsWith("/") || candidate.startsWith("//")) return "/profile.html";
    const destination = new URL(candidate, location.origin);
    return destination.origin === location.origin ? destination.pathname + destination.search + destination.hash : "/profile.html";
  }

  function showMessage(text) {
    message.textContent = text;
    message.classList.remove("hidden");
    message.classList.remove("success");
  }
  function setMode(mode) {
    const signup = mode === "signup";
    loginForm.classList.toggle("hidden", signup);
    signupForm.classList.toggle("hidden", !signup);
    tabs.forEach(function (tab) { tab.classList.toggle("active", tab.dataset.authMode === mode); });
    message.classList.add("hidden");
  }
  tabs.forEach(function (tab) {
    tab.addEventListener("click", function () { setMode(tab.dataset.authMode); });
  });

  async function submit(form, endpoint) {
    const button = form.querySelector("button[type=submit]");
    button.disabled = true;
    message.classList.add("hidden");
    const body = Object.fromEntries(new FormData(form).entries());
    try {
      const result = await window.ScopeWing.api(endpoint, { method: "POST", body: body });
      if (!result.token || !result.user) throw new Error("The account service returned an incomplete session.");
      window.ScopeWing.setSession(result);
      location.href = getReturnUrl();
    } catch (error) {
      showMessage(error.message + (error.message.includes("fetch") ? " Check that the ScopeWing backend is running." : ""));
    } finally {
      button.disabled = false;
    }
  }

  loginForm.addEventListener("submit", function (event) {
    event.preventDefault();
    if (!loginForm.reportValidity()) return;
    submit(loginForm, "/api/auth/login");
  });
  signupForm.addEventListener("submit", function (event) {
    event.preventDefault();
    if (!signupForm.reportValidity()) return;
    submit(signupForm, "/api/auth/register");
  });

  if (window.ScopeWing.getToken()) location.replace(getReturnUrl());
})();
