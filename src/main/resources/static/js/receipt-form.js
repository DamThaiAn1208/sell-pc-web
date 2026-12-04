// Gợi ý cho form lập phiếu nhập: điền sẵn giá nhập lần trước, hiện tồn kho và tóm tắt phiếu.
// Việc thêm/xóa dòng và tính thành tiền vẫn do app.js xử lý.
window.onPage(signal => {
  const body = document.querySelector("[data-receipt-lines]");
  const summary = document.querySelector("[data-receipt-summary]");
  if (!body || !summary) return;
  const number = new Intl.NumberFormat("vi-VN");

  function showStock(row) {
    const option = row.querySelector('[data-field="productId"]').selectedOptions[0];
    row.querySelector("[data-stock-hint]").textContent =
      option && option.value ? `Đang tồn: ${number.format(option.dataset.stock)} cái` : "";
  }

  function showSummary() {
    let products = 0, units = 0;
    body.querySelectorAll("tr").forEach(row => {
      if (!row.querySelector('[data-field="productId"]').value) return;
      products += 1;
      units += Number(row.querySelector('[data-field="quantity"]').value || 0);
    });
    summary.textContent = products ? `${products} dòng sản phẩm · ${number.format(units)} cái` : "Chưa chọn sản phẩm nào.";
  }

  body.addEventListener("change", event => {
    if (!event.target.matches('[data-field="productId"]')) return;
    const row = event.target.closest("tr");
    const cost = row.querySelector('[data-field="unitCost"]');
    const option = event.target.selectedOptions[0];
    cost.value = option.value ? Number(option.dataset.cost) : "";
    showStock(row);
    cost.dispatchEvent(new Event("input", { bubbles: true }));
  });
  // Bỏ dấu và chữ hoa để gõ "ban phim" vẫn ra "Bàn phím".
  const fold = text => text.toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/đ/g, "d");

  // Ô tìm ([data-product-search]) nằm sẵn trong receipt-form.html, ngay trên ô chọn sản phẩm của từng dòng.
  // Danh sách đầy đủ của mỗi ô chọn được nhớ lại ở lần gõ đầu, để lọc xong vẫn khôi phục được.
  const lists = new WeakMap();
  function listOf(select) {
    if (!lists.has(select)) {
      const options = Array.from(select.options).slice(1);
      lists.set(select, {
        placeholder: select.options[0],
        label: select.options[0].textContent,
        options,
        keys: new Map(options.map(option => [option, fold(option.textContent)]))
      });
    }
    return lists.get(select);
  }

  function matches(search, list) {
    const words = fold(search.value).split(/\s+/).filter(Boolean);
    return list.options.filter(option => words.every(word => list.keys.get(option).includes(word)));
  }

  body.addEventListener("input", event => {
    if (!event.target.matches("[data-product-search]")) return;
    const search = event.target;
    const select = search.closest("td").querySelector('[data-field="productId"]');
    const list = listOf(select);
    const found = matches(search, list);
    const keep = select.value;
    // Món đang chọn luôn còn trong danh sách để không bị mất khi gõ tìm món khác.
    const shown = list.options.filter(option => found.includes(option) || option.value === keep);
    list.placeholder.textContent = !search.value.trim() ? list.label : found.length ? `${found.length} kết quả` : "Không tìm thấy sản phẩm";
    select.replaceChildren(list.placeholder, ...shown);
    select.value = keep;
  });

  // Enter trong ô tìm chọn kết quả đầu tiên và nhảy sang ô số lượng; không được gửi cả phiếu.
  body.addEventListener("keydown", event => {
    if (event.key !== "Enter" || !event.target.matches("[data-product-search]")) return;
    event.preventDefault();
    const search = event.target;
    const row = search.closest("tr");
    const select = row.querySelector('[data-field="productId"]');
    const first = matches(search, listOf(select))[0];
    if (!first) return;
    select.value = first.value;
    select.dispatchEvent(new Event("change", { bubbles: true }));
    search.value = "";
    search.dispatchEvent(new Event("input", { bubbles: true }));
    row.querySelector('[data-field="quantity"]').focus();
  });

  body.addEventListener("input", showSummary);
  new MutationObserver(showSummary).observe(body, { childList: true });
  body.querySelectorAll("tr").forEach(showStock);
  showSummary();
});
