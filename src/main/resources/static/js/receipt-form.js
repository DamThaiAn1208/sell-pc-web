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
  body.addEventListener("input", showSummary);
  new MutationObserver(showSummary).observe(body, { childList: true });
  body.querySelectorAll("tr").forEach(showStock);
  showSummary();
});
