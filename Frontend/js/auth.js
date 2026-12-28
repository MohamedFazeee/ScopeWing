(function () {
  "use strict";
  const loginForm = document.getElementById("login-form");
  const signupForm = document.getElementById("signup-form");
  const otpForm = document.getElementById("otp-form");
  const otpEmail = document.getElementById("otp-email");
  const otpInput = document.getElementById("otp-input");
  const resendButton = document.getElementById("resend-otp");
  const message = document.getElementById("auth-error");
  const tabs = document.querySelectorAll("[data-auth-mode]");
  let otpPending = false;

  function showMessage(text, success) {
    message.textContent = text;
    message.classList.remove("hidden");
    message.classList.toggle("success", Boolean(success));
  }
  function setMode(mode) {
    const signup = mode === "signup";
    loginForm.classList.toggle("hidden", signup);
    signupForm.classList.toggle("hidden", !signup || otpPending);
    otpForm.classList.toggle("hidden", !signup || !otpPending);
    tabs.forEach(function (tab) { tab.classList.toggle("active", tab.dataset.authMode === mode); });
    message.classList.add("hidden");
  }
  tabs.forEach(function (tab) {
    tab.addEventListener("click", function () { setMode(tab.dataset.authMode); });
  });

  async function submitLogin(form) {
    const button = form.querySelector("button[type=submit]");
    button.disabled = true;
    message.classList.add("hidden");
    try {
      const result = await window.ScopeWing.api("/api/auth/login", {
        method: "POST",
        body: Object.fromEntries(new FormData(form).entries())
      });
      if (!result.token || !result.user) throw new Error("The account service returned an incomplete session.");
      window.ScopeWing.setSession(result);
      location.href = "/profile.html";
    } catch (error) {
      showMessage(error.message + (error.message.includes("fetch") ? " Check that the ScopeWing backend is running." : ""));
    } finally {
      button.disabled = false;
    }
  }

  loginForm.addEventListener("submit", function (event) {
    event.preventDefault();
    if (!loginForm.reportValidity()) return;
    submitLogin(loginForm);
  });

  async function requestOtp(button) {
    button.disabled = true;
    message.classList.add("hidden");
    try {
      const body = Object.fromEntries(new FormData(signupForm).entries());
      await window.ScopeWing.api("/api/auth/send-otp", { method: "POST", body: body });
      otpPending = true;
      otpEmail.textContent = body.email;
      signupForm.classList.add("hidden");
      otpForm.classList.remove("hidden");
      otpInput.focus();
      showMessage("Verification code sent. Check your inbox.", true);
    } catch (error) {
      showMessage(error.message + (error.message.includes("fetch") ? " Check that the ScopeWing backend is running." : ""));
    } finally {
      button.disabled = false;
    }
  }

  signupForm.addEventListener("submit", function (event) {
    event.preventDefault();
    if (!signupForm.reportValidity()) return;
    requestOtp(signupForm.querySelector("button[type=submit]"));
  });
  resendButton.addEventListener("click", function () {
    requestOtp(resendButton);
  });
  otpForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (!otpForm.reportValidity()) return;
    const button = otpForm.querySelector("button[type=submit]");
    button.disabled = true;
    message.classList.add("hidden");
    try {
      const result = await window.ScopeWing.api("/api/auth/verify-otp", {
        method: "POST",
        body: { email: otpEmail.textContent, otp: otpInput.value }
      });
      if (!result.token || !result.user) throw new Error("The account service returned an incomplete session.");
      window.ScopeWing.setSession(result);
      showMessage("Email verified. Your account is ready.", true);
      window.setTimeout(function () { location.href = "/profile.html"; }, 800);
    } catch (error) {
      showMessage(error.message + (error.message.includes("fetch") ? " Check that the ScopeWing backend is running." : ""));
    } finally {
      button.disabled = false;
    }
  });

  if (window.ScopeWing.getToken()) location.replace("/profile.html");
})();
