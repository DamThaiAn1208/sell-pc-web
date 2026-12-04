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
  const fold = text => text.toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/đ/g, "d");

  // Ô tìm đặt trên ô chọn sản phẩm: lọc danh sách theo mã/tên, Enter chọn kết quả đầu tiên.
  function addSearch(row) {
    const select = row.querySelector('[data-field="productId"]');
    if (!select || row.querySelector("[data-product-search]")) return;
    const placeholder = select.options[0];
    const label = placeholder.textContent;
    const options = Array.from(select.options).slice(1);
    const keys = new Map(options.map(option => [option, fold(option.textContent)]));
    const input = document.createElement("input");
    input.type = "search";
    input.className = "input";
    input.placeholder = "Tìm theo mã hoặc tên sản phẩm";
    input.autocomplete = "off";
    input.setAttribute("aria-label", "Tìm sản phẩm nhập");
    input.setAttribute("data-product-search", "");
    select.before(input);

    function matches() {
      const words = fold(input.value).split(/\s+/).filter(Boolean);
      return options.filter(option => words.every(word => keys.get(option).includes(word)));
    }

    input.addEventListener("input", () => {
      const found = matches();
      const keep = select.value;
      // Món đang chọn luôn còn trong danh sách để không bị mất khi gõ tìm món khác.
      const shown = options.filter(option => found.includes(option) || option.value === keep);
      placeholder.textContent = !input.value.trim() ? label : found.length ? `${found.length} kết quả` : "Không tìm thấy sản phẩm";
      select.replaceChildren(placeholder, ...shown);
      select.value = keep;
    });
    input.addEventListener("keydown", event => {
      if (event.key !== "Enter") return;
      event.preventDefault();   // Enter trong ô tìm không được gửi cả phiếu
      const first = matches()[0];
      if (!first) return;
      select.value = first.value;
      select.dispatchEvent(new Event("change", { bubbles: true }));
      input.value = "";
      input.dispatchEvent(new Event("input"));
      row.querySelector('[data-field="quantity"]').focus();
    });
  }

  function prepareRows() {
    body.querySelectorAll("tr").forEach(addSearch);
    showSummary();
  }

  body.addEventListener("input", showSummary);
  new MutationObserver(prepareRows).observe(body, { childList: true });
  body.querySelectorAll("tr").forEach(showStock);
  prepareRows();
});
