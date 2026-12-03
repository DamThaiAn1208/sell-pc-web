window.onPage(signal => {
  const layout = document.querySelector(".catalog-layout");
  const sidebar = layout?.querySelector("[data-filter-sidebar]");
  const originalPanel = sidebar?.querySelector("[data-filter-panel]");
  if (!originalPanel) return;

  const priceFields = form => [...form.querySelectorAll("[data-money]")];
  const priceDigits = field => moneyDigits(field.value);
  const priceEdited = form => form && priceFields(form).some(field =>
    priceDigits(field) !== moneyDigits(field.defaultValue.replace(/\.\d{1,2}$/, "")));

  function syncPriceSlider(form) {
    const slider = form?.querySelector("[data-price-slider]");
    if (!slider) return;
    const [from, to] = priceFields(form);
    const [lower, upper] = slider.querySelectorAll('input[type="range"]');
    const min = Number(lower.min);
    const max = Math.min(Number.MAX_SAFE_INTEGER,
      Math.max(Number(lower.max), Number(priceDigits(from)), Number(priceDigits(to))));
    if (max <= min) return;
    lower.max = upper.max = String(max);
    const toValue = priceDigits(to) ? Number(priceDigits(to)) : max;
    const fromValue = priceDigits(from) ? Number(priceDigits(from)) : min;
    upper.value = String(Math.min(toValue, max));
    lower.value = String(Math.min(fromValue, upper.valueAsNumber));
    lower.setAttribute("aria-valuetext", formatVnd(lower.valueAsNumber));
    upper.setAttribute("aria-valuetext", formatVnd(upper.valueAsNumber));
    slider.style.setProperty("--price-from", ((lower.valueAsNumber - min) / (max - min) * 100) + "%");
    slider.style.setProperty("--price-to", ((upper.valueAsNumber - min) / (max - min) * 100) + "%");
    slider.toggleAttribute("data-at-upper-bound", lower.valueAsNumber === max);
    from.placeholder = groupMoney(String(min));
    to.placeholder = groupMoney(String(max));
    slider.hidden = false;
  }

  function updatePriceThumb(thumb, amount) {
    const slider = thumb.closest("[data-price-slider]");
    const [lower, upper] = slider.querySelectorAll('input[type="range"]');
    const [from, to] = priceFields(slider.closest("form"));
    const isLower = thumb === lower;
    const min = isLower ? Number(thumb.min) : lower.valueAsNumber;
    const max = isLower ? upper.valueAsNumber : Number(thumb.max);
    const field = isLower ? from : to;
    field.value = groupMoney(String(Math.min(max, Math.max(min, Math.round(amount)))));
    field.dispatchEvent(new Event("input", {bubbles: true}));
  }

  function priceIncrement(min, max) {
    return 10 ** Math.max(0, Math.floor(Math.log10((max - min) / 100)));
  }

  function checkPrice(form, focus = false) {
    const [from, to] = priceFields(form);
    const min = priceDigits(from), max = priceDigits(to);
    const invalid = !!(min && max && BigInt(min) > BigInt(max));
    const error = form.querySelector("[data-filter-error]");
    error.hidden = !invalid;
    if (invalid) error.textContent = "Giá từ không được lớn hơn giá đến.";
    for (const field of [from, to]) {
      if (invalid) field.setAttribute("aria-invalid", "true");
      else field.removeAttribute("aria-invalid");
    }
    if (invalid && focus) {
      from.closest("details").open = true;
      from.focus();
    }
    return !invalid;
  }

  layout.addEventListener("submit", event => {
    if (!event.defaultPrevented && event.target.matches("[data-filter-price]") && !checkPrice(event.target, true)) {
      event.preventDefault();
      event.stopPropagation();
    }
  }, true);

  const dialog = layout.querySelector("[data-filter-dialog]");
  if (!dialog?.showModal) return;
  const trigger = layout.querySelector("[data-filter-open]");
  const body = dialog.querySelector("[data-filter-dialog-body]");
  const confirm = dialog.querySelector("[data-filter-apply]");
  const reset = dialog.querySelector("[data-filter-reset]");
  const status = dialog.querySelector("[data-filter-status]");
  const mobile = matchMedia("(max-width: 640px)");
  let panel = originalPanel;
  let draft;
  let pending;

  const priceForm = () => panel.querySelector("[data-filter-price]");
  const showStatus = (message = "", error = false) => {
    status.textContent = message;
    status.hidden = !message;
    status.dataset.error = error;
  };
  const updateFooter = () => {
    confirm.disabled = !!pending;
    confirm.textContent = priceEdited(priceForm()) ? "Xem sản phẩm" : `Xem ${panel.dataset.resultCount} sản phẩm`;
    reset.href = panel.dataset.clearFiltersUrl;
    reset.hidden = Number(panel.dataset.appliedCount) === 0 && !priceEdited(priceForm());
  };

  function updatePrices(url, form) {
    for (const field of priceFields(form)) {
      const value = priceDigits(field);
      if (value) url.searchParams.set(field.name, value);
      else url.searchParams.delete(field.name);
    }
  }

  const detailsIn = root => [...root.querySelectorAll("details[data-filter-section]")];
  async function preview(url, source) {
    if (pending) return;
    const request = new AbortController();
    pending = request;
    const statusUrl = new URL(url);
    statusUrl.searchParams.set("filterPreview", "true");
    body.setAttribute("aria-busy", "true");
    showStatus("Đang cập nhật…");
    updateFooter();
    const section = source.closest("details[data-filter-section]")?.dataset.filterSection;
    const clickedChoice = source.matches("[data-filter-choice]") ? source.textContent.trim() : null;
    try {
      const response = await fetch(statusUrl, {signal: request.signal});
      if (!response.ok) throw new Error("Could not load the filter preview");
      const html = new DOMParser().parseFromString(await response.text(), "text/html");
      const nextPanel = html.querySelector("[data-filter-panel]");
      if (!nextPanel) throw new Error("Missing filter panel");
      if (request.signal.aborted || !dialog.open) return;
      const expanded = new Map(detailsIn(panel).map(group => [group.dataset.filterSection, group.open]));
      for (const group of detailsIn(nextPanel)) {
        if (expanded.has(group.dataset.filterSection)) group.open = expanded.get(group.dataset.filterSection);
      }
      nextPanel.querySelectorAll("[data-money]").forEach(field => {
        field.value = groupMoney(field.value.replace(/\.\d{1,2}$/, ""));
      });
      syncPriceSlider(nextPanel.querySelector("[data-filter-price]"));
      const scrollTop = body.scrollTop;
      panel.replaceWith(nextPanel);
      panel = nextPanel;
      draft = url;
      body.scrollTop = scrollTop;
      const nextGroup = detailsIn(panel).find(group => group.dataset.filterSection === section);
      const nextChoice = clickedChoice && nextGroup && [...nextGroup.querySelectorAll("[data-filter-choice]")]
        .find(link => link.textContent.trim() === clickedChoice);
      if (nextGroup) (nextChoice || nextGroup.querySelector("summary")).focus({preventScroll: true});
      else if (!dialog.contains(document.activeElement)) dialog.querySelector("[data-filter-close]").focus();
      showStatus();
    } catch {
      if (!request.signal.aborted) showStatus("Không tải được bộ lọc. Hãy thử lại.", true);
    } finally {
      if (pending === request) {
        pending = undefined;
        body.removeAttribute("aria-busy");
        updateFooter();
      }
    }
  }

  trigger.addEventListener("click", () => {
    draft = new URL(window.location.href);
    draft.searchParams.delete("filterPreview");
    body.append(panel);
    showStatus();
    updateFooter();
    dialog.showModal();
  });
  dialog.querySelector("[data-filter-close]").addEventListener("click", () => dialog.close());
  dialog.addEventListener("close", () => {
    pending?.abort();
    pending = undefined;
    body.removeAttribute("aria-busy");
    sidebar.append(originalPanel);
    body.replaceChildren();
    panel = originalPanel;
    if (mobile.matches) trigger.focus();
  });
  mobile.addEventListener("change", () => {
    if (!mobile.matches && dialog.open) dialog.close();
  }, { signal });
  dialog.addEventListener("click", event => {
    const link = event.target.closest("[data-filter-choice], [data-filter-reset]");
    if (!link || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
    event.preventDefault();
    event.stopPropagation();
    if (pending) return;
    const url = new URL(link.href);
    const form = priceForm();
    if (link !== reset && link.closest('[data-filter-section="price"]') === null && priceEdited(form)) {
      if (!checkPrice(form, true)) return;
      updatePrices(url, form);
    }
    preview(url, link);
  }, true);
  dialog.addEventListener("submit", event => {
    const form = event.target;
    if (!form.matches("[data-filter-form]")) return;
    event.preventDefault();
    event.stopPropagation();
    if (pending || (form.matches("[data-filter-price]") && !checkPrice(form, true))) return;
    const url = new URL(form.action);
    for (const [name, value] of new FormData(form)) {
      if (value.trim()) url.searchParams.set(name, value.trim());
    }
    preview(url, form);
  }, true);
  layout.addEventListener("input", event => {
    const form = event.target.closest("[data-filter-price]");
    if (!form) return;
    if (event.target.matches("[data-price-min], [data-price-max]")) {
      updatePriceThumb(event.target, event.target.valueAsNumber);
      return;
    }
    if (!event.target.matches("[data-money]")) return;
    syncPriceSlider(form);
    if (!form.querySelector("[data-filter-error]").hidden) checkPrice(form);
    if (dialog.open) updateFooter();
  });
  layout.addEventListener("keydown", event => {
    const thumb = event.target;
    if (!thumb.matches("[data-price-min], [data-price-max]")) return;
    const increment = priceIncrement(Number(thumb.min), Number(thumb.max));
    const adjustments = {
      ArrowLeft: -increment, ArrowDown: -increment, ArrowRight: increment, ArrowUp: increment,
      PageDown: -10 * increment, PageUp: 10 * increment
    };
    if (!(event.key in adjustments)) return;
    event.preventDefault();
    updatePriceThumb(thumb, thumb.valueAsNumber + adjustments[event.key]);
  });
  layout.addEventListener("pointerdown", event => {
    const slider = event.target;
    if (!slider.matches("[data-price-slider]") || event.button !== 0) return;
    const [lower, upper] = slider.querySelectorAll('input[type="range"]');
    const track = slider.getBoundingClientRect();
    const thumbSize = parseFloat(getComputedStyle(slider).getPropertyValue("--price-thumb-size"));
    const min = Number(lower.min), max = Number(lower.max);
    const ratio = Math.max(0, Math.min(1, (event.clientX - track.left - thumbSize / 2) / (track.width - thumbSize)));
    const amount = min + (max - min) * ratio;
    const leftDistance = Math.abs(amount - lower.valueAsNumber);
    const rightDistance = Math.abs(amount - upper.valueAsNumber);
    const thumb = leftDistance === rightDistance
      ? (amount < lower.valueAsNumber ? lower : upper)
      : (leftDistance < rightDistance ? lower : upper);
    const increment = priceIncrement(min, max);
    thumb.focus({preventScroll: true});
    updatePriceThumb(thumb, min + Math.round((amount - min) / increment) * increment);
  });
  confirm.addEventListener("click", () => {
    if (pending) return;
    const form = priceForm();
    if (form && !checkPrice(form, true)) return;
    if (priceEdited(form)) {
      updatePrices(draft, form);
      draft.searchParams.delete("page");
    }
    dialog.close();
    window.visit(draft.href);
  });
  layout.querySelector("[data-filter-sort]").addEventListener("change", event => {
    window.visit(event.target.value);
  });
  syncPriceSlider(priceForm());
  layout.setAttribute("data-filter-enhanced", "");
});
