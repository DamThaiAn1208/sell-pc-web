window.onPage(signal => {
  const tray = document.querySelector("[data-compare-tray]");
  if (!tray) return;

  const storageKey = "pcspace.compare.v1";
  const maxProducts = 4;
  const toggleTray = tray.querySelector("[data-compare-tray-toggle]");
  const toggleText = tray.querySelector("[data-compare-toggle-text]");
  const feedback = document.querySelector("[data-compare-status]");
  const list = tray.querySelector("[data-compare-list]");
  const open = tray.querySelector("[data-compare-open]");
  const heading = tray.querySelector("[data-compare-tray-heading]");
  const picker = document.querySelector("[data-compare-picker]");
  const searchInput = picker.querySelector("[data-compare-search-input]");
  const searchNote = picker.querySelector("[data-compare-search-note]");
  const results = picker.querySelector("[data-compare-results]");
  const switcher = document.querySelector("[data-compare-switch]");
  const toggles = [...document.querySelectorAll("[data-compare-toggle]")];
  const comparePage = document.querySelector("[data-compare-page]");
  const compared = [...document.querySelectorAll("[data-compare-column]")].map(readProduct);
  const idPattern = /^[1-9]\d{0,18}$/;
  const narrow = window.matchMedia("(max-width: 900px)");
  let selected = loadSelection();
  let collapsed = narrow.matches;
  let feedbackTimer, message = "", pending, pickerContext, searchTimer, searchRequest;
  // A shared link may hold someone else's list: the saved selection follows this page only when both are the same.
  const requested = (new URLSearchParams(location.search).get("ids") || "").split(",").filter(Boolean);
  const ownPage = !selected.length
      || (selected.every(item => requested.includes(item.id)) && requested.every(id => selected.some(item => item.id === id)));

  function readProduct(element) {
    return {
      id: element.dataset.productId,
      categoryId: element.dataset.categoryId,
      categoryName: element.dataset.categoryName,
      name: element.dataset.productName,
      image: element.dataset.productImage,
      price: element.dataset.productPrice
    };
  }

  function loadSelection() {
    try {
      const stored = JSON.parse(localStorage.getItem(storageKey) || "[]");
      if (!Array.isArray(stored)) return [];
      const valid = [];
      for (const item of stored) {
        if (valid.length === maxProducts) break;
        if (!item || typeof item.id !== "string" || !idPattern.test(item.id)
            || typeof item.categoryId !== "string" || !idPattern.test(item.categoryId)
            || typeof item.name !== "string" || !item.name.trim() || item.name.length > 200) continue;
        if (valid.some(product => product.id === item.id)
            || (valid.length && valid[0].categoryId !== item.categoryId)) continue;
        valid.push(item);
      }
      return valid;
    } catch {
      return [];
    }
  }

  function saveSelection(products) {
    selected = products;
    try {
      localStorage.setItem(storageKey, JSON.stringify(products));
    } catch {
      // Selection still works on the current page when storage is unavailable.
    }
    renderSelection();
  }

  function compareUrl(products) {
    const url = new URL(tray.dataset.comparePath, location.origin);
    if (products.length) url.searchParams.set("ids", products.map(product => product.id).join(","));
    return url;
  }

  // Shown in the dock heading for a moment, and read out by screen readers.
  function announce(text) {
    clearTimeout(feedbackTimer);
    message = text;
    feedback.textContent = text;
    renderHeading();
    feedbackTimer = setTimeout(() => { message = ""; feedback.textContent = ""; renderHeading(); }, 3600);
  }

  function renderHeading() {
    heading.textContent = message || `Đã chọn ${selected.length}/${maxProducts}`;
  }

  function element(tag, properties, ...children) {
    const node = Object.assign(document.createElement(tag), properties);
    node.append(...children);
    return node;
  }

  function formatPrice(value) {
    return Number(value) > 0 ? Number(value).toLocaleString("vi-VN") + "đ" : "";
  }

  function thumbnail(src) {
    const image = element("img", { alt: "" });
    if (typeof src === "string" && /^(\/(?!\/)|https:\/\/)/.test(src)) image.src = src;
    return image;
  }

  function slot(product) {
    const remove = element("button", { type: "button", className: "compare-remove", textContent: "×" });
    remove.dataset.compareRemove = "";
    remove.dataset.productId = product.id;
    remove.setAttribute("aria-label", "Bỏ " + product.name);
    const text = element("div", { className: "compare-slot-text" },
        element("span", { textContent: product.name, title: product.name }), element("b", { textContent: formatPrice(product.price) }));
    return element("li", { className: "compare-slot" }, thumbnail(product.image), text, remove);
  }

  function emptySlot() {
    const add = element("button", { type: "button", className: "compare-slot-add", textContent: "+ Thêm sản phẩm" });
    add.dataset.compareAdd = "";
    return element("li", {}, add);
  }

  function renderSelection() {
    tray.hidden = !selected.length || Boolean(comparePage);
    tray.classList.toggle("is-collapsed", collapsed);
    toggleTray.setAttribute("aria-expanded", String(!collapsed));
    toggleText.textContent = collapsed ? "Xem danh sách" : "Thu gọn";
    renderHeading();
    const ready = selected.length >= 2;
    open.textContent = ready ? `So sánh (${selected.length})` : "Chọn thêm 1 sản phẩm";
    open.setAttribute("aria-disabled", String(!ready));
    if (ready) open.href = compareUrl(selected).href;
    else open.removeAttribute("href");
    list.replaceChildren(...selected.map(slot), ...Array.from({ length: maxProducts - selected.length }, emptySlot));
    for (const button of toggles) {
      const active = selected.some(product => product.id === button.dataset.productId);
      button.hidden = false;
      button.setAttribute("aria-pressed", String(active));
      button.querySelector("[data-compare-toggle-label]").textContent = !active ? "So sánh"
          : button.parentElement.classList.contains("product-links") ? "Đang so sánh" : "Đã chọn";
    }
  }

  function openPicker(context) {
    pickerContext = context;
    searchInput.value = "";
    results.replaceChildren();
    picker.showModal();
    searchInput.focus();
    search();
  }

  // Reuses the header search API; only products of the exact same category can be compared.
  async function search() {
    searchRequest?.abort();
    searchRequest = new AbortController();
    const url = new URL(tray.dataset.compareSearch, location.origin);
    url.search = new URLSearchParams({ q: searchInput.value.trim() || pickerContext.categoryName || "",
        categoryId: pickerContext.categoryId, fast: "true" });
    searchNote.textContent = "Đang tìm…";
    try {
      const response = await fetch(url, { signal: searchRequest.signal });
      if (!response.ok) throw new Error(String(response.status));
      const found = (await response.json()).results.filter(item => String(item.categoryId) === pickerContext.categoryId);
      searchNote.textContent = found.length
          ? (pickerContext.categoryName ? `Chỉ hiện sản phẩm loại ${pickerContext.categoryName}.` : "")
          : "Không tìm thấy sản phẩm phù hợp.";
      results.replaceChildren(...found.map(resultRow));
    } catch (error) {
      if (error.name === "AbortError") return;
      searchNote.textContent = "Không tải được danh sách. Hãy thử lại.";
      results.replaceChildren();
    }
  }

  function resultRow(item) {
    const product = { id: String(item.id), categoryId: String(item.categoryId), categoryName: pickerContext.categoryName,
        name: item.name, image: item.imageUrl, price: String(item.price) };
    const taken = pickerContext.products.some(other => other.id === product.id);
    const text = element("span", {}, product.name, element("b", { textContent: formatPrice(product.price) }));
    const button = element("button", { type: "button", disabled: taken }, thumbnail(product.image), text,
        element("strong", { textContent: taken ? "Đã chọn" : "Thêm" }));
    button.addEventListener("click", () => { picker.close(); pickerContext.add(product); });
    return element("li", {}, button);
  }

  searchInput.addEventListener("input", () => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(search, 250);
  });
  for (const dialog of [picker, switcher]) {
    dialog.addEventListener("click", event => {
      if (event.target === dialog || event.target.closest("[data-compare-dialog-close]")) dialog.close();
    });
  }
  switcher.querySelector("[data-compare-replace]").addEventListener("click", () => {
    switcher.close();
    saveSelection([pending]);
    announce("Đã bắt đầu danh sách mới.");
  });

  function addToSelection(product) {
    if (selected.length >= maxProducts) return announce("Tối đa 4 sản phẩm.");
    saveSelection([...selected, product]);
    announce(`Đã chọn ${selected.length}/${maxProducts} sản phẩm.`);
  }

  for (const button of toggles) {
    button.addEventListener("click", () => {
      const product = readProduct(button);
      if (selected.some(item => item.id === product.id)) {
        saveSelection(selected.filter(item => item.id !== product.id));
        announce("Đã bỏ sản phẩm.");
      } else if (selected.length && selected[0].categoryId !== product.categoryId) {
        pending = product;
        switcher.querySelector("[data-compare-switch-text]").textContent =
            `Bạn đang so sánh ${selected[0].categoryName || "một loại khác"}. Chỉ so sánh được sản phẩm cùng loại. `
            + `Xóa danh sách cũ để bắt đầu so sánh ${product.categoryName}?`;
        switcher.showModal();
      } else {
        addToSelection(product);
      }
    });
  }

  toggleTray.addEventListener("click", () => { collapsed = !collapsed; renderSelection(); });
  narrow.addEventListener("change", () => { collapsed = narrow.matches; renderSelection(); }, { signal });
  const dockSize = new ResizeObserver(() => document.documentElement.style.setProperty("--compare-dock", tray.offsetHeight + "px"));
  dockSize.observe(tray);
  signal.addEventListener("abort", () => dockSize.disconnect());
  window.addEventListener("storage", event => {
    if (event.key === storageKey || event.key === null) {
      selected = loadSelection();
      renderSelection();
    }
  }, { signal });
  window.addEventListener("pageshow", event => {
    if (event.persisted) {
      selected = loadSelection();
      renderSelection();
    }
  }, { signal });
  tray.querySelector("[data-compare-clear]").addEventListener("click", () => {
    const firstSelectedToggle = toggles.find(button => button.getAttribute("aria-pressed") === "true");
    saveSelection([]);
    (firstSelectedToggle || document.querySelector(".header-search input"))?.focus();
  });
  list.addEventListener("click", event => {
    if (event.target.closest("[data-compare-add]")) {
      openPicker({ categoryId: selected[0].categoryId, categoryName: selected[0].categoryName, products: selected, add: addToSelection });
      return;
    }
    const remove = event.target.closest("[data-compare-remove]");
    if (!remove) return;
    const previousIndex = selected.findIndex(item => item.id === remove.dataset.productId);
    saveSelection(selected.filter(item => item.id !== remove.dataset.productId));
    const next = list.querySelectorAll("[data-compare-remove]");
    (next[Math.min(previousIndex, next.length - 1)] || document.querySelector(".header-search input"))?.focus();
    announce("Đã bỏ sản phẩm.");
  });
  renderSelection();

  if (!comparePage) return;

  function showProducts(products) {
    if (ownPage) saveSelection(products);
    window.visit(compareUrl(products).href);
  }

  comparePage.querySelector("[data-compare-add-products]")?.addEventListener("click", event => {
    if (!compared.length) return;
    event.preventDefault();
    openPicker({ categoryId: compared[0].categoryId, categoryName: compared[0].categoryName, products: compared,
        add: product => showProducts([...compared, product]) });
  });
  for (const button of comparePage.querySelectorAll("[data-compare-remove]")) {
    button.hidden = false;
    button.addEventListener("click", () => showProducts(compared.filter(product => product.id !== button.dataset.productId)));
  }

  const filter = comparePage.querySelector("[data-compare-differences]");
  if (filter) {
    const rows = [...comparePage.querySelectorAll("[data-compare-row]")];
    const empty = comparePage.querySelector("[data-compare-no-differences]");
    filter.closest("[data-compare-filter]").hidden = false;
    const updateRows = () => {
      for (const row of rows) row.hidden = filter.checked && row.dataset.different !== "true";
      empty.hidden = !filter.checked || rows.some(row => !row.hidden);
    };
    filter.addEventListener("change", updateRows);
    updateRows();
  }

  const scroll = comparePage.querySelector("[data-compare-scroll]");
  const scrollTools = comparePage.querySelector("[data-compare-scroll-tools]");
  if (scroll && scrollTools) {
    const back = scrollTools.querySelector("[data-compare-scroll-back]");
    const forward = scrollTools.querySelector("[data-compare-scroll-forward]");
    const column = scroll.querySelector("thead th:nth-child(2)");
    const updateScroll = () => {
      const end = scroll.scrollWidth - scroll.clientWidth;
      scrollTools.hidden = end <= 1;
      back.disabled = scroll.scrollLeft <= 1;
      forward.disabled = scroll.scrollLeft >= end - 1;
    };
    back.addEventListener("click", () => scroll.scrollBy({left: -column.offsetWidth}));
    forward.addEventListener("click", () => scroll.scrollBy({left: column.offsetWidth}));
    scroll.addEventListener("scroll", updateScroll, {passive: true});
    const tableSize = new ResizeObserver(updateScroll);
    tableSize.observe(scroll);
    signal.addEventListener("abort", () => tableSize.disconnect());
    updateScroll();
  }

  const copy = comparePage.querySelector("[data-compare-copy]");
  if (copy) {
    copy.hidden = false;
    copy.addEventListener("click", async () => {
      const url = compareUrl(compared).href;
      try {
        await navigator.clipboard.writeText(url);
        announce("Đã sao chép liên kết.");
        copy.textContent = "Đã sao chép";
        setTimeout(() => { copy.textContent = "Sao chép liên kết"; }, 2000);
      } catch {
        const input = comparePage.querySelector("[data-compare-share-url]");
        input.value = url;
        input.hidden = false;
        input.focus();
        input.select();
      }
    });
  }
});
