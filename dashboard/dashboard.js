/* The ledger's only moving parts: a ground switch, a tooltip, and a fade. */

(() => {
  const root = document.documentElement;
  root.classList.add("js");

  // ---- ground ----
  const KEY = "iqra-ledger-ground";
  const saved = localStorage.getItem(KEY);
  if (saved === "parchment" || saved === "night") root.dataset.theme = saved;

  const theme = document.getElementById("theme");
  const label = () => {
    theme.textContent = root.dataset.theme === "parchment" ? "Night" : "Parchment";
  };
  label();
  theme.addEventListener("click", () => {
    root.dataset.theme = root.dataset.theme === "parchment" ? "night" : "parchment";
    localStorage.setItem(KEY, root.dataset.theme);
    label();
  });

  // ---- tooltip ----
  const tip = document.getElementById("tip");
  let active = null;

  const place = (x, y) => {
    const pad = 14;
    const box = tip.getBoundingClientRect();
    let left = x + 14;
    let top = y + 14;
    if (left + box.width > window.innerWidth - pad) left = x - box.width - 14;
    if (top + box.height > window.innerHeight - pad) top = y - box.height - 14;
    tip.style.left = `${Math.max(pad, left)}px`;
    tip.style.top = `${Math.max(pad, top)}px`;
  };

  const show = (el, x, y) => {
    const text = el.getAttribute("data-tip");
    if (!text) return;
    active = el;
    tip.innerHTML = text;
    tip.hidden = false;
    place(x, y);
  };

  const hide = () => {
    active = null;
    tip.hidden = true;
  };

  document.addEventListener("pointerover", (e) => {
    const el = e.target.closest?.("[data-tip]");
    if (el) show(el, e.clientX, e.clientY);
  });
  document.addEventListener("pointermove", (e) => {
    if (active) place(e.clientX, e.clientY);
  });
  document.addEventListener("pointerout", (e) => {
    if (active && !active.contains(e.relatedTarget)) hide();
  });
  document.addEventListener("focusin", (e) => {
    const el = e.target.closest?.("[data-tip]");
    if (!el) return;
    const r = el.getBoundingClientRect();
    show(el, r.left + r.width / 2, r.top + r.height / 2);
  });
  document.addEventListener("focusout", hide);
  window.addEventListener("scroll", hide, { passive: true });

  // ---- reveal ----
  if (!matchMedia("(prefers-reduced-motion: reduce)").matches && "IntersectionObserver" in window) {
    const io = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        entry.target.classList.add("in");
        io.unobserve(entry.target);
      }
    }, { threshold: 0.06, rootMargin: "0px 0px -20px 0px" });
    document.querySelectorAll(".reveal").forEach((el) => io.observe(el));
  } else {
    document.querySelectorAll(".reveal").forEach((el) => el.classList.add("in"));
  }
})();
