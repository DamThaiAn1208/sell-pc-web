// Money inputs show "5.490.000" but submit plain digits; VND has no minor unit.
const moneyDigits = text => text.replace(/\D/g, "");
const groupMoney = text => moneyDigits(text).replace(/^0+(?=\d)/, "").replace(/\B(?=(\d{3})+(?!\d))/g, ".");
const formatVnd = amount => new Intl.NumberFormat("vi-VN").format(amount) + "đ";
// shortcut: a stored fraction (1000.50) is dropped on load; keep decimals if a non-VND currency is ever needed.
document.querySelectorAll("[data-money]").forEach(input => input.value = groupMoney(input.value.replace(/\.\d{1,2}$/, "")));
document.addEventListener("input", event => {
  const input = event.target;
  if (!input.matches("[data-money]")) return;
  const digitsAfterCaret = moneyDigits(input.value.slice(input.selectionStart)).length;
  input.value = groupMoney(input.value);
  let caret = input.value.length;
  for (let seen = 0; caret > 0 && seen < digitsAfterCaret; caret--) if (input.value[caret - 1] !== ".") seen++;
  // Stay left of a separator, or Backspace would only delete a dot that gets re-inserted (Delete is the mirror case).
  if (event.inputType !== "deleteContentForward" && input.value[caret - 1] === ".") caret--;
  input.setSelectionRange(caret, caret);
});
document.addEventListener("formdata", event => event.target.querySelectorAll("[data-money][name]").forEach(input => event.formData.set(input.name, moneyDigits(input.value))));
document.querySelectorAll(".notice-close").forEach(button => button.addEventListener("click", () => button.closest(".notice").remove()));
document.querySelectorAll("[data-sort]").forEach(link => { const url = new URL(window.location.href); url.searchParams.set("sort", link.dataset.sort); url.searchParams.delete("page"); link.href = url.pathname + url.search; });
document.querySelectorAll("[data-page]").forEach(link => { const url = new URL(window.location.href); url.searchParams.set("page", link.dataset.page); link.href = url.pathname + url.search; });
document.querySelectorAll("[data-quantity]").forEach(control => {
  const input = control.querySelector("input[type=number]");
  control.querySelectorAll("button[data-step]").forEach(button => button.addEventListener("click", () => {
    const min = Number(input.min || 1), max = Number(input.max || 999);
    input.value = Math.max(min, Math.min(max, Number(input.value || min) + Number(button.dataset.step)));
    input.dispatchEvent(new Event("change", {bubbles:true}));
    if (control.dataset.autosubmit === "true") control.closest("form").requestSubmit();
  }));
});
document.querySelectorAll("[data-password-toggle]").forEach(button => button.addEventListener("click", () => { const input = document.getElementById(button.dataset.passwordToggle); const visible = input.type === "password"; input.type = visible ? "text" : "password"; const use = button.querySelector("use"); use.setAttribute("href", use.getAttribute("href").replace(/#.*/, visible ? "#eye-off" : "#eye")); button.setAttribute("aria-label", visible ? "Ẩn mật khẩu" : "Hiện mật khẩu"); button.setAttribute("aria-pressed", String(visible)); }));
document.querySelectorAll(".product-gallery").forEach(gallery => {
  const image = gallery.querySelector("[data-main-image]");
  const thumbnails = gallery.querySelectorAll("[data-gallery-src]");
  thumbnails.forEach(button => button.addEventListener("click", () => {
    image.src = button.dataset.gallerySrc;
    thumbnails.forEach(thumbnail => thumbnail.setAttribute("aria-pressed", String(thumbnail === button)));
  }));
});
const paymentChoices = document.querySelectorAll('input[name="paymentMethod"]');
const updatePayment = () => { const selected = document.querySelector('input[name="paymentMethod"]:checked'); document.querySelectorAll("[data-bank-info]").forEach(box => box.hidden = !selected || selected.value !== "BANK_TRANSFER"); };
paymentChoices.forEach(input => input.addEventListener("change", updatePayment)); updatePayment();
document.querySelectorAll("[data-toggle-sidebar]").forEach(button => button.addEventListener("click", () => { const sidebar = document.getElementById("admin-sidebar"); const open = sidebar.classList.toggle("is-open"); button.setAttribute("aria-expanded", String(open)); }));
document.addEventListener("click", event => { const sidebar = document.getElementById("admin-sidebar"); if (sidebar && sidebar.classList.contains("is-open") && !sidebar.contains(event.target) && !event.target.closest("[data-toggle-sidebar]")) { sidebar.classList.remove("is-open"); document.querySelector("[data-toggle-sidebar]")?.setAttribute("aria-expanded", "false"); } });
document.querySelectorAll("form[data-confirm]").forEach(form => form.addEventListener("submit", event => {
  if (form.dataset.confirmed === "true") return;
  event.preventDefault();
  const dialog = document.createElement("dialog"); dialog.className = "modal";
  const heading = document.createElement("h3"); heading.textContent = form.dataset.confirmTitle || "Xác nhận thao tác";
  const text = document.createElement("p"); text.textContent = form.dataset.confirm;
  const actions = document.createElement("div"); actions.className = "row";
  const cancel = document.createElement("button"); cancel.type = "button"; cancel.className = "btn btn-secondary"; cancel.textContent = "Quay lại";
  const confirm = document.createElement("button"); confirm.type = "button"; confirm.className = "btn btn-danger"; confirm.textContent = "Xác nhận";
  cancel.addEventListener("click", () => dialog.close());
  confirm.addEventListener("click", () => { dialog.close(); form.dataset.confirmed = "true"; form.requestSubmit(event.submitter); });
  dialog.addEventListener("close", () => dialog.remove());
  actions.append(cancel, confirm); dialog.append(heading,text,actions); document.body.append(dialog); dialog.showModal();
}));
const receiptBody = document.querySelector("[data-receipt-lines]");
const receiptTemplate = document.querySelector("#receipt-line-template");
if (receiptBody && receiptTemplate) {
  const reindex = () => { receiptBody.querySelectorAll("tr").forEach((row, index) => row.querySelectorAll("[data-field]").forEach(input => input.name = "lines[" + index + "]." + input.dataset.field)); updateTotal(); };
  const updateTotal = () => { let total = 0; receiptBody.querySelectorAll("tr").forEach(row => { const qty = Number(row.querySelector('[data-field="quantity"]').value || 0), cost = Number(moneyDigits(row.querySelector('[data-field="unitCost"]').value)); total += qty * cost; const display = row.querySelector("[data-line-total]"); if (display) display.textContent = formatVnd(qty * cost); }); const display = document.querySelector("[data-receipt-total]"); if (display) display.textContent = formatVnd(total); };
  document.querySelector("[data-add-receipt-line]")?.addEventListener("click", () => { if (receiptBody.children.length >= 100) return; receiptBody.append(receiptTemplate.content.cloneNode(true)); reindex(); });
  receiptBody.addEventListener("click", event => { const button = event.target.closest("[data-remove-receipt-line]"); if (button && receiptBody.children.length > 1) { button.closest("tr").remove(); reindex(); } });
  receiptBody.addEventListener("input", updateTotal); reindex();
}
// Revenue charts open on the newest period instead of the oldest.
document.querySelectorAll(".chart").forEach(chart => chart.scrollLeft = chart.scrollWidth);
const mega = document.querySelector(".mega");
if (mega) {
  mega.querySelectorAll(".mega-toggle").forEach(button => button.addEventListener("click", () => button.setAttribute("aria-expanded", String(button.closest(".mega-group").classList.toggle("is-open")))));
  // Dims the page below the header while the menu is open; a click on it closes the menu.
  const backdrop = document.createElement("div");
  backdrop.className = "mega-backdrop";
  document.body.append(backdrop);
  mega.addEventListener("toggle", () => backdrop.classList.toggle("is-open", mega.open));
  document.addEventListener("click", event => { if (!mega.contains(event.target)) mega.open = false; });
  document.addEventListener("keydown", event => { if (event.key === "Escape" && mega.open) { mega.open = false; mega.querySelector("summary").focus(); } });
}
// Looping carousel: each slide sits at an offset from the current one; the slide that wraps around jumps without animating.
document.querySelectorAll("[data-carousel]").forEach(root => {
  const slides = [...root.querySelectorAll("[data-slide]")], dots = [...root.querySelectorAll("[data-carousel-dot]")];
  const pause = root.querySelector("[data-carousel-pause]");
  if (slides.length < 2) { root.querySelectorAll("button").forEach(button => button.hidden = true); return; }
  let current = 0, paused = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const render = () => {
    slides.forEach((slide, index) => {
      const offset = (index - current + slides.length + 1) % slides.length - 1;
      // First render places slides without animating, or the last slide sweeps across the banner on page load.
      slide.style.transition = slide.dataset.offset === undefined || Math.abs(offset - Number(slide.dataset.offset)) > 1 ? "none" : "";
      slide.style.transform = "translateX(" + offset * 100 + "%)";
      slide.style.visibility = Math.abs(offset) > 1 ? "hidden" : "";
      slide.dataset.offset = offset;
      slide.inert = offset !== 0;
    });
    dots.forEach((dot, index) => dot.setAttribute("aria-current", String(index === current)));
  };
  const go = index => { current = (index + slides.length) % slides.length; render(); };
  const showPause = () => { const use = pause.querySelector("use"); use.setAttribute("href", use.getAttribute("href").replace(/#.*/, paused ? "#play" : "#pause")); pause.setAttribute("aria-pressed", String(paused)); pause.setAttribute("aria-label", paused ? "Tiếp tục tự chuyển" : "Tạm dừng tự chuyển"); };
  root.querySelectorAll("[data-carousel-step]").forEach(button => button.addEventListener("click", () => go(current + Number(button.dataset.carouselStep))));
  dots.forEach((dot, index) => dot.addEventListener("click", () => go(index)));
  pause.addEventListener("click", () => { paused = !paused; showPause(); });
  setInterval(() => { if (!paused && !document.hidden && !root.matches(":hover") && !root.querySelector(":focus-visible")) go(current + 1); }, 4000);
  render();
  showPause();
});
// Brand marquee: motion this long needs a pause control.
document.querySelectorAll("[data-marquee]").forEach(root => {
  const button = root.querySelector("[data-marquee-pause]");
  button.addEventListener("click", () => {
    const paused = root.classList.toggle("is-paused");
    const use = button.querySelector("use");
    use.setAttribute("href", use.getAttribute("href").replace(/#.*/, paused ? "#play" : "#pause"));
    button.setAttribute("aria-pressed", String(paused));
    button.setAttribute("aria-label", paused ? "Cho dải thương hiệu chạy tiếp" : "Tạm dừng dải thương hiệu");
  });
});
// Home rows: a brand tab shows that brand's products in place and points "Xem tất cả" at it.
document.querySelectorAll("[data-shelf]").forEach(shelf => {
  const group = shelf.querySelector("[data-shelf-tabs]"), all = shelf.querySelector("[data-shelf-all]");
  const tabs = [...group.querySelectorAll("[data-shelf-tab]")];
  tabs.forEach(tab => tab.addEventListener("click", () => {
    tabs.forEach(other => other.setAttribute("aria-pressed", String(other === tab)));
    shelf.querySelectorAll("[data-shelf-panel]").forEach(panel => { panel.hidden = panel.dataset.shelfPanel !== tab.dataset.shelfTab; });
    all.href = tab.dataset.href;
  }));
  group.hidden = false;
});
// Phones start with the filter panel closed so the results show first.
document.querySelectorAll(".filter-disclosure").forEach(panel => { if (window.matchMedia("(max-width: 640px)").matches) panel.removeAttribute("open"); });
// Product page: the bottom buy bar shows whenever the main buy buttons are off screen (on phones they start below the image).
const backToTop = document.querySelector(".back-to-top");
if (backToTop) {
  const toggleBackToTop = () => backToTop.classList.toggle("show", window.scrollY > 400);
  window.addEventListener("scroll", toggleBackToTop, { passive: true });
  toggleBackToTop();
}
const buyForm = document.querySelector("[data-buy-form]"), stickyBuy = document.querySelector("[data-sticky-buy]");
if (buyForm && stickyBuy) new IntersectionObserver(([entry]) => { stickyBuy.hidden = entry.isIntersecting; }).observe(buyForm);
// Header search: live semantic + keyword/category suggestions; Enter still opens the full results page.
document.querySelectorAll(".header-search").forEach(form => {
  const input = form.querySelector("input[name=q]");
  const base = new URL(form.action).pathname.replace(/products$/, "");
  const box = document.createElement("div");
  box.className = "search-suggest"; box.id = "search-suggest"; box.hidden = true;
  form.append(box);
  input.setAttribute("autocomplete", "off"); input.setAttribute("aria-controls", box.id);
  let timer, pending, lastQuery = null;
  const close = () => { box.hidden = true; };
  const appendHighlighted = (parent, text, query) => {
    const cleanText = text || "";
    const needle = (query || "").trim().toLowerCase();
    if (!needle) { parent.textContent = cleanText; return; }
    const lower = cleanText.toLowerCase();
    const idx = lower.indexOf(needle);
    if (idx < 0) { parent.textContent = cleanText; return; }
    if (idx > 0) parent.append(document.createTextNode(cleanText.slice(0, idx)));
    const mark = document.createElement("mark");
    mark.textContent = cleanText.slice(idx, idx + needle.length);
    parent.append(mark);
    if (idx + needle.length < cleanText.length) parent.append(document.createTextNode(cleanText.slice(idx + needle.length)));
  };
  const suggestRow = item => {
    const link = document.createElement("a");
    link.className = "search-suggest-keyword";
    link.href = base + (item.url || "products").replace(/^\//, "");
    const tag = document.createElement("span");
    tag.className = "search-suggest-tag" + (item.type === "category" ? " is-category" : "");
    if (item.type === "category") tag.textContent = "Danh mục";
    else tag.innerHTML = '<svg class="icon" aria-hidden="true"><use href="' + base + 'images/icons.svg#search"></use></svg>';
    const label = document.createElement("span");
    label.className = "search-suggest-kw-text";
    label.textContent = item.label || "";
    link.append(tag, label);
    return link;
  };
  const productRow = (item, q) => {
    const link = document.createElement("a");
    link.className = "search-suggest-product";
    link.href = base + "products/" + item.id;
    const image = new Image(44, 44);
    image.src = item.imageUrl || (base + "images/product-pc.svg");
    image.alt = "";
    const meta = document.createElement("div");
    meta.className = "search-suggest-meta";
    const name = document.createElement("span");
    name.className = "search-suggest-name";
    appendHighlighted(name, item.name, q);
    const sub = document.createElement("small");
    sub.className = "search-suggest-sub";
    sub.textContent = item.configSummary || item.category || "";
    meta.append(name, sub);
    const price = document.createElement("strong");
    price.className = "search-suggest-price";
    price.textContent = formatVnd(item.price);
    link.append(image, meta, price);
    return link;
  };
  const render = (data, q) => {
    const nodes = [];
    const suggestions = Array.isArray(data.suggestions) ? data.suggestions : [];
    const results = Array.isArray(data.results) ? data.results : [];
    if (suggestions.length) {
      const heading = document.createElement("div");
      heading.className = "search-suggest-label";
      heading.textContent = q ? "Từ khóa & danh mục" : "Gợi ý tìm kiếm";
      nodes.push(heading, ...suggestions.map(suggestRow));
    }
    if (q && results.length) {
      const heading = document.createElement("div");
      heading.className = "search-suggest-label";
      heading.textContent = "Sản phẩm gợi ý";
      nodes.push(heading, ...results.slice(0, 6).map(item => productRow(item, q)));
    }
    if (q && results.length) {
      const footer = document.createElement("a");
      footer.className = "search-suggest-all";
      footer.href = base + "products?q=" + encodeURIComponent(q);
      footer.textContent = "Xem tất cả " + data.totalMatches + " kết quả cho “" + q + "”";
      nodes.push(footer);
    } else if (q && !results.length && !suggestions.length) {
      const empty = document.createElement("p");
      empty.className = "search-suggest-all";
      empty.textContent = "Không tìm thấy sản phẩm phù hợp";
      nodes.push(empty);
    }
    if (!nodes.length) return close();
    box.replaceChildren(...nodes);
    box.hidden = false;
  };
  const loadSuggestions = async q => {
    pending?.abort();
    pending = new AbortController();
    try {
      const response = await fetch(base + "api/vector-search?q=" + encodeURIComponent(q) + "&fast=true", {signal: pending.signal});
      if (!response.ok) return close();
      const data = await response.json();
      lastQuery = q;
      render(data, q);
    } catch (error) { if (error.name !== "AbortError") close(); }
  };
  input.addEventListener("input", () => {
    clearTimeout(timer);
    const q = input.value.trim();
    timer = setTimeout(() => loadSuggestions(q), q ? 180 : 0);
  });
  const openOnInteract = () => {
    const q = input.value.trim();
    if (box.children.length && lastQuery === q) { box.hidden = false; return; }
    clearTimeout(timer);
    loadSuggestions(q);
  };
  input.addEventListener("focus", openOnInteract);
  input.addEventListener("click", openOnInteract);
  form.addEventListener("keydown", event => {
    const links = [...box.querySelectorAll("a")], index = links.indexOf(document.activeElement);
    if (event.key === "Escape") { close(); input.focus(); }
    else if (event.key === "ArrowDown" && !box.hidden && links.length) { event.preventDefault(); links[Math.min(index + 1, links.length - 1)].focus(); }
    else if (event.key === "ArrowUp" && index >= 0) { event.preventDefault(); (index === 0 ? input : links[index - 1]).focus(); }
  });
  document.addEventListener("click", event => { if (!form.contains(event.target)) close(); });
});

// Helper function to show Toastify notifications
window.showToast = function(message, type = "success") {
  if (typeof Toastify === "undefined") {
    console.log(message);
    return;
  }
  Toastify({
    text: message,
    duration: 3500,
    close: true,
    gravity: "top",
    position: "right",
    stopOnFocus: true,
    className: "toast-" + (type || "success"),
  }).showToast();
};

// Auto-trigger Toastify for Spring Flash messages (redirect.addFlashAttribute)
document.addEventListener("DOMContentLoaded", () => {
  document.querySelectorAll(".flash-area .notice-success span").forEach(el => {
    const text = el.textContent?.trim();
    if (text) window.showToast(text, "success");
  });
  document.querySelectorAll(".flash-area .notice-error span").forEach(el => {
    const text = el.textContent?.trim();
    if (text) window.showToast(text, "error");
  });
});
