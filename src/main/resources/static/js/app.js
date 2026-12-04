// Money inputs show "5.490.000" but submit plain digits; VND has no minor unit.
const moneyDigits = text => text.replace(/\D/g, "");
const groupMoney = text => moneyDigits(text).replace(/^0+(?=\d)/, "").replace(/\B(?=(\d{3})+(?!\d))/g, ".");
const formatVnd = amount => new Intl.NumberFormat("vi-VN").format(amount) + "đ";
// shortcut: a stored fraction (1000.50) is dropped on load; keep decimals if a non-VND currency is ever needed.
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
// "Thêm" on admin list pages opens the empty popup in place. Capture phase: htmx would otherwise load the link first.
document.addEventListener("click", event => {
  const link = event.target.closest("[data-dialog-open]");
  const dialog = link && document.getElementById(link.dataset.dialogOpen);
  if (!dialog || dialog.dataset.mode !== "new" || event.ctrlKey || event.metaKey || event.shiftKey) return;
  event.preventDefault();
  event.stopImmediatePropagation();
  dialog.showModal();
  dialog.querySelector("input:not([type=hidden]), select")?.focus();
}, true);
document.addEventListener("submit", event => {
  const form = event.target;
  if (!form.matches("form[data-confirm]") || form.dataset.confirmed === "true") return;
  event.preventDefault();
  event.stopImmediatePropagation();
  const submitter = event.submitter;
  const dialog = document.createElement("dialog"); dialog.className = "modal";
  const heading = document.createElement("h3"); heading.textContent = form.dataset.confirmTitle || "Xác nhận thao tác";
  const text = document.createElement("p"); text.textContent = form.dataset.confirm;
  const actions = document.createElement("div"); actions.className = "row";
  const cancel = document.createElement("button"); cancel.type = "button"; cancel.className = "btn btn-secondary"; cancel.textContent = "Quay lại";
  const confirm = document.createElement("button"); confirm.type = "button"; confirm.className = "btn btn-danger"; confirm.textContent = "Xác nhận";
  cancel.addEventListener("click", () => dialog.close());
  confirm.addEventListener("click", () => { dialog.close(); form.dataset.confirmed = "true"; form.requestSubmit(submitter); });
  dialog.addEventListener("close", () => dialog.remove());
  actions.append(cancel, confirm); dialog.append(heading,text,actions); document.body.append(dialog); dialog.showModal();
}, true);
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

// htmx swaps the page body instead of reloading. Each script registers its page setup here; it runs now and
// after every swap, and the signal ends whatever the previous page attached to document, window or a timer.
const pageSetups = [];
let page = new AbortController();
const runSetup = setup => { try { setup(page.signal); } catch (error) { console.error(error); } };
window.onPage = setup => { pageSetups.push(setup); runSetup(setup); };
// Moves to an address the same way a clicked link does.
window.visit = url => {
  if (!window.htmx || !document.body.hasAttribute("hx-boost")) { window.location.assign(url); return; }
  const link = document.createElement("a");
  link.href = url;
  link.hidden = true;
  document.body.append(link);
  window.htmx.process(link);
  link.click();
};
if (window.htmx) {
  // Back and Forward load the page again: a stored snapshot would keep script-added elements.
  Object.assign(window.htmx.config, { historyCacheSize: 0, refreshOnHistoryMiss: true });
  // hx-boost sits on each page's <body>; the sign-in pages leave it out and always load in full.
  let swapped = false;
  // Scripts add their own body classes (has-chat), so only the frame classes are compared.
  const frame = body => ["admin-shell", "auth-page"].find(name => body.classList.contains(name)) || "shop";
  document.addEventListener("htmx:beforeSwap", event => {
    const detail = event.detail, response = detail.xhr;
    if (detail.target !== document.body || response.status === 204) return;
    const html = (response.getResponseHeader("Content-Type") || "").includes("text/html");
    const next = html ? new DOMParser().parseFromString(response.responseText, "text/html") : null;
    // Downloads, and pages with a different frame (store, admin, sign-in), need a real page load.
    if (!next || frame(next.body) !== frame(document.body)) {
      detail.shouldSwap = false;
      // A refused form post (expired session) cannot be opened as a page; reload the one the visitor is on.
      if (response.status >= 400 && detail.requestConfig.verb !== "get") window.location.reload();
      else window.location.assign(response.responseURL || detail.pathInfo.finalRequestPath);
      return;
    }
    detail.shouldSwap = true;
    detail.isError = false;
    page.abort();
    swapped = true;
  });
  document.addEventListener("htmx:afterSettle", () => {
    if (!swapped) return;
    swapped = false;
    page = new AbortController();
    pageSetups.forEach(runSetup);
  });
  // htmx reads field values itself, so money inputs are cleaned here as well as on "formdata".
  document.addEventListener("htmx:configRequest", event => {
    const form = event.detail.elt.closest("form");
    form?.querySelectorAll("[data-money][name]").forEach(input => event.detail.parameters[input.name] = moneyDigits(input.value));
  });
  document.addEventListener("htmx:beforeRequest", () => document.documentElement.classList.add("is-loading"));
  document.addEventListener("htmx:afterRequest", () => document.documentElement.classList.remove("is-loading"));
  document.addEventListener("htmx:sendError", () => window.showToast("Không kết nối được máy chủ. Hãy thử lại.", "error"));
}

window.onPage(signal => {
  document.querySelectorAll("[data-money]").forEach(input => input.value = groupMoney(input.value.replace(/\.\d{1,2}$/, "")));
  document.querySelectorAll(".notice-close").forEach(button => button.addEventListener("click", () => button.closest(".notice")?.remove()));
  document.querySelectorAll("[data-sort]").forEach(link => { const url = new URL(window.location.href); url.searchParams.set("sort", link.dataset.sort); url.searchParams.delete("page"); link.href = url.pathname + url.search; window.htmx?.process(link); });
  document.querySelectorAll("[data-page]").forEach(link => { const url = new URL(window.location.href); url.searchParams.set("page", link.dataset.page); link.href = url.pathname + url.search; window.htmx?.process(link); });
  document.querySelectorAll("[data-quantity]").forEach(control => {
    const input = control.querySelector("input[type=number]");
    control.querySelectorAll("button[data-step]").forEach(button => button.addEventListener("click", () => {
      const min = Number(input.min || 1), max = Number(input.max || 999);
      input.value = Math.max(min, Math.min(max, Number(input.value || min) + Number(button.dataset.step)));
      input.dispatchEvent(new Event("change", {bubbles:true}));
    }));
  });
  // Cart: changing a quantity (buttons or typing) saves it. "Đặt hàng" first waits for an unsaved quantity.
  const checkoutLink = document.querySelector("[data-cart-checkout]");
  let leavingForCheckout = false;
  const cartInputs = [...document.querySelectorAll('[data-autosubmit="true"] input[type=number]')];
  const saveQuantity = input => {
    if (!input.value && !input.validity.badInput) input.value = input.defaultValue;
    if (input.value !== input.defaultValue || input.validity.badInput) input.form.requestSubmit();
  };
  cartInputs.forEach(input => {
    input.addEventListener("change", () => { if (!leavingForCheckout) saveQuantity(input); });
    // Enter would submit once for "change" and once for the form itself.
    input.addEventListener("keydown", event => { if (event.key === "Enter") { event.preventDefault(); input.blur(); } });
  });
  checkoutLink?.addEventListener("pointerdown", () => leavingForCheckout = true);
  ["pointerup", "pointercancel"].forEach(type => document.addEventListener(type, () => {
    if (leavingForCheckout) setTimeout(() => {
      if (!leavingForCheckout) return;
      leavingForCheckout = false;
      cartInputs.forEach(saveQuantity);
    }, 300);
  }, {signal}));
  checkoutLink?.addEventListener("click", async event => {
    leavingForCheckout = false;
    const input = cartInputs.find(i => i.value !== i.defaultValue || i.validity.badInput);
    if (!input) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    if (!input.value && !input.validity.badInput) { input.value = input.defaultValue; checkoutLink.click(); return; }
    if (!input.reportValidity()) return;
    try {
      const response = await fetch(input.form.action, {method: "POST", body: new URLSearchParams(new FormData(input.form))});
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const error = page.querySelector(".notice-error span")?.textContent;
      if (!response.ok || error) { window.showToast(error || "Không cập nhật được số lượng. Hãy thử lại.", "error"); input.value = input.defaultValue; return; }
      input.defaultValue = input.value;
      checkoutLink.click();
    } catch { window.showToast("Không kết nối được máy chủ. Hãy thử lại.", "error"); }
  }, {capture: true});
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
  document.querySelector('#checkout-form [aria-invalid="true"]')?.focus();
  const sidebarToggle = document.querySelector("[data-toggle-sidebar]");
  const adminSidebar = document.getElementById("admin-sidebar");
  if (sidebarToggle && adminSidebar) {
    const closeButton = adminSidebar.querySelector("[data-close-sidebar]");
    const mobileSidebar = window.matchMedia("(max-width: 640px)");
    const closeSidebar = (restoreFocus = false) => {
      if (!adminSidebar.classList.contains("is-open")) return;
      adminSidebar.classList.remove("is-open");
      sidebarToggle.setAttribute("aria-expanded", "false");
      if (restoreFocus) sidebarToggle.focus();
    };
    sidebarToggle.addEventListener("click", () => {
      if (adminSidebar.classList.contains("is-open")) return closeSidebar(true);
      adminSidebar.classList.add("is-open");
      sidebarToggle.setAttribute("aria-expanded", "true");
      closeButton.focus({ preventScroll: true });
    });
    closeButton.addEventListener("click", () => closeSidebar(true));
    document.addEventListener("keydown", event => {
      if (event.key === "Escape" && adminSidebar.classList.contains("is-open")) {
        event.preventDefault();
        closeSidebar(true);
      }
    }, { signal });
    document.addEventListener("click", event => {
      if (!adminSidebar.contains(event.target) && !sidebarToggle.contains(event.target)) closeSidebar();
    }, { signal });
    document.addEventListener("focusin", event => {
      if (!adminSidebar.contains(event.target) && !sidebarToggle.contains(event.target)) closeSidebar();
    }, { signal });
    mobileSidebar.addEventListener("change", () => closeSidebar(), { signal });
  }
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
    document.addEventListener("click", event => { if (!mega.contains(event.target)) mega.open = false; }, { signal });
    document.addEventListener("keydown", event => { if (event.key === "Escape" && mega.open) { mega.open = false; mega.querySelector("summary").focus(); } }, { signal });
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
    const timer = setInterval(() => { if (!paused && !document.hidden && !root.matches(":hover") && !root.querySelector(":focus-visible")) go(current + 1); }, 4000);
    signal.addEventListener("abort", () => clearInterval(timer));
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
      window.htmx?.process(all);
    }));
    group.hidden = false;
  });
  // Product page: the bottom buy bar shows whenever the main buy buttons are off screen (on phones they start below the image).
  const backToTop = document.querySelector(".back-to-top");
  if (backToTop) {
    const toggleBackToTop = () => backToTop.classList.toggle("show", window.scrollY > 400);
    window.addEventListener("scroll", toggleBackToTop, { passive: true, signal });
    toggleBackToTop();
  }
  const buyForm = document.querySelector("[data-buy-form]"), stickyBuy = document.querySelector("[data-sticky-buy]");
  if (buyForm && stickyBuy) {
    const observer = new IntersectionObserver(([entry]) => { stickyBuy.hidden = entry.isIntersecting; });
    observer.observe(buyForm);
    signal.addEventListener("abort", () => observer.disconnect());
  }
  // Header search: live semantic + keyword/category suggestions; Enter still opens the full results page.
  document.querySelectorAll(".header-search").forEach(form => {
    const input = form.querySelector("input[name=q]");
    const base = new URL(form.action).pathname.replace(/products$/, "");
    const box = document.createElement("div");
    box.className = "search-suggest"; box.id = "search-suggest"; box.hidden = true;
    const status = document.createElement("span");
    status.className = "sr-only";
    status.setAttribute("role", "status");
    form.append(box, status);
    input.setAttribute("autocomplete", "off");
    input.setAttribute("aria-controls", box.id);
    input.setAttribute("aria-autocomplete", "list");
    let timer, pending, lastQuery, announcement;
    let restoringFocus = false;
    const cancelLoad = () => {
      clearTimeout(timer);
      timer = undefined;
      pending?.abort();
      pending = undefined;
    };
    const close = (message = "") => {
      cancelLoad();
      box.hidden = true;
      status.textContent = message;
    };
    const show = () => {
      box.hidden = false;
      status.textContent = announcement;
    };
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
      lastQuery = q;
      announcement = q && !results.length && !suggestions.length
        ? "Không tìm thấy sản phẩm phù hợp."
        : "Có gợi ý tìm kiếm. Nhấn mũi tên xuống để xem.";
      show();
    };
    const loadSuggestions = async q => {
      pending?.abort();
      const request = new AbortController();
      pending = request;
      try {
        const response = await fetch(base + "api/vector-search?q=" + encodeURIComponent(q) + "&fast=true", {signal: request.signal});
        const data = response.ok ? await response.json() : null;
        if (pending !== request) return;
        if (!response.ok) return close();
        render(data, q);
      } catch {
        if (pending === request) close();
      } finally {
        if (pending === request) pending = undefined;
      }
    };
    input.addEventListener("input", () => {
      close();
      const q = input.value.trim();
      timer = setTimeout(() => {
        timer = undefined;
        loadSuggestions(q);
      }, q ? 180 : 0);
    });
    const openOnInteract = () => {
      if (restoringFocus) return;
      const q = input.value.trim();
      if (box.children.length && lastQuery === q) { show(); return; }
      cancelLoad();
      loadSuggestions(q);
    };
    input.addEventListener("focus", openOnInteract);
    input.addEventListener("click", openOnInteract);
    form.addEventListener("keydown", event => {
      if (event.key === "Escape" && (!box.hidden || timer !== undefined || pending)) {
        event.preventDefault();
        restoringFocus = true;
        input.focus();
        restoringFocus = false;
        close("Đã đóng gợi ý tìm kiếm.");
        return;
      }
      if (event.key === "ArrowDown" && box.hidden && document.activeElement === input && !pending && timer === undefined) {
        openOnInteract();
      }
      const links = [...box.querySelectorAll("a")], index = links.indexOf(document.activeElement);
      if (event.key === "ArrowDown" && !box.hidden && links.length) { event.preventDefault(); links[Math.min(index + 1, links.length - 1)].focus(); }
      else if (event.key === "ArrowUp" && index >= 0) { event.preventDefault(); (index === 0 ? input : links[index - 1]).focus(); }
    });
    form.addEventListener("focusout", event => {
      if (event.relatedTarget && !form.contains(event.relatedTarget)) close();
    });
    document.addEventListener("click", event => { if (!form.contains(event.target)) close(); }, { signal });
    signal.addEventListener("abort", cancelLoad);
  });

  // Add/edit popups on admin list pages: "Thêm" opens the empty form in place; an edit or a failed save opens it on load.
  document.querySelectorAll("dialog[data-form-dialog]").forEach(dialog => {
    dialog.querySelectorAll("[data-dialog-close]").forEach(button => button.addEventListener("click", () => dialog.close()));
    // ?new=1 is where "Thêm" leads from an edit, so the empty form opens there too.
    if (dialog.dataset.open === "true" || new URLSearchParams(location.search).has("new")) dialog.showModal();
  });

  // Auto-trigger Toastify for Spring Flash messages (redirect.addFlashAttribute)
    document.querySelectorAll("[data-flash-success]").forEach(el => {
      const text = el.textContent?.trim();
      if (text) window.showToast(text, "success");
    });
    document.querySelectorAll(".flash-area .notice-error span").forEach(el => {
      const text = el.textContent?.trim();
      if (text) window.showToast(text, "error");
    });
});
